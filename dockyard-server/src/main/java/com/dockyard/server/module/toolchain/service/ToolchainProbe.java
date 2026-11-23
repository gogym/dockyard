package com.dockyard.server.module.toolchain.service;

import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Toolchain version probing: runs {@code {homePath}/bin/{binary} <version args>} and takes the first
 * non-empty output line.
 * <p>
 * Supports both the platform host (direct process execution) and build machines (SSH execution);
 * shared by save validation and auto-detection
 */
public final class ToolchainProbe {

    /** Type -> probe binary and version args */
    private static final Map<String, String[]> TYPE_BINARIES = new LinkedHashMap<>();

    static {
        TYPE_BINARIES.put("jdk", new String[]{"java", "-version"});
        TYPE_BINARIES.put("maven", new String[]{"mvn", "-version"});
        // node rejects -version (bad option, exit code 9) and only accepts --version/-v
        TYPE_BINARIES.put("node", new String[]{"node", "--version"});
        TYPE_BINARIES.put("gradle", new String[]{"gradle", "--version"});
    }

    /** Probe timeout for save validation (seconds) */
    public static final int SAVE_TIMEOUT_SECONDS = 15;

    /** Per-probe timeout during auto-detection (bulk scan), avoiding long waits when many dirs exist */
    public static final int SCAN_TIMEOUT_SECONDS = 8;

    private ToolchainProbe() {
    }

    public static boolean isSupportedType(String type) {
        return type != null && TYPE_BINARIES.containsKey(type);
    }

    public static List<String> supportedTypes() {
        return new ArrayList<>(TYPE_BINARIES.keySet());
    }

    /**
     * Executable file name for the type (java / mvn / node / gradle)
     */
    public static String binaryOf(String type) {
        String[] spec = TYPE_BINARIES.get(type);
        if (spec == null) {
            throw new IllegalArgumentException("Unsupported toolchain type: " + type);
        }
        return spec[0];
    }

    /**
     * Version args for the type (-version / --version; each tool accepts different forms)
     */
    public static String versionArgOf(String type) {
        String[] spec = TYPE_BINARIES.get(type);
        if (spec == null) {
            throw new IllegalArgumentException("Unsupported toolchain type: " + type);
        }
        return spec[1];
    }

    /**
     * Probes the version on the platform host, throwing on failure (save/re-probe)
     */
    public static String probeLocal(String type, String homePath) {
        return probeLocal(type, homePath, SAVE_TIMEOUT_SECONDS, true, Map.of());
    }

    /**
     * Probes the version on the platform host (with extra env vars, e.g. JAVA_HOME/PATH injected by a
     * registered JDK toolchain), throwing on failure
     */
    public static String probeLocal(String type, String homePath, Map<String, String> extraEnv) {
        return probeLocal(type, homePath, SAVE_TIMEOUT_SECONDS, true, extraEnv);
    }

    /**
     * Probes the version on the platform host, returning null on failure (auto-detection)
     */
    public static String probeLocalQuietly(String type, String homePath) {
        return probeLocalQuietly(type, homePath, Map.of());
    }

    /**
     * Probes the version on the platform host (with extra env vars), returning null on failure (auto-detection)
     */
    public static String probeLocalQuietly(String type, String homePath, Map<String, String> extraEnv) {
        try {
            return probeLocal(type, homePath, SCAN_TIMEOUT_SECONDS, false, extraEnv);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Checks whether the executable exists and is runnable (no process spawned)
     */
    public static boolean existsLocally(String type, String homePath) {
        return LocalShell.resolveToolExecutable(homePath, binaryOf(type)) != null;
    }

    private static String probeLocal(String type, String homePath, int timeoutSeconds, boolean strict,
                                     Map<String, String> extraEnv) {
        String[] binarySpec = TYPE_BINARIES.get(type);
        if (binarySpec == null) {
            throw new IllegalArgumentException("Unsupported toolchain type: " + type);
        }
        String binary = binarySpec[0];
        String binPath = LocalShell.resolveToolExecutable(homePath, binary);
        if (binPath == null) {
            if (!strict) {
                return null;
            }
            throw new IllegalArgumentException("Executable not found, tried: "
                    + String.join(", ", LocalShell.toolCandidates(homePath, binary)) + "; verify the install home dir");
        }
        String lowerPath = binPath.toLowerCase(Locale.ROOT);
        List<String> argv = lowerPath.endsWith(".cmd") || lowerPath.endsWith(".bat")
                ? List.of("cmd.exe", "/c", binPath, binarySpec[1])
                : List.of(binPath, binarySpec[1]);
        try {
            ProcessBuilder pb = new ProcessBuilder(argv);
            // Extra env vars (e.g. JAVA_HOME/PATH injected by a registered platform-host JDK toolchain):
            // written over the inherited environment; ProcessBuilder bypasses the shell so ~/.bashrc and
            // other interactive configs never load, and mvn/gradle only honor JAVA_HOME from the process env
            if (!extraEnv.isEmpty()) {
                pb.environment().putAll(extraEnv);
            }
            pb.redirectErrorStream(true);
            Process process = pb.start();
            String version;
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                version = reader.lines()
                        .filter(line -> !line.isBlank())
                        .findFirst()
                        .map(String::trim)
                        .orElse(null);
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS) || process.exitValue() != 0) {
                if (!strict) {
                    return null;
                }
                throw new IllegalArgumentException("Toolchain probe failed (" + binPath + " " + binarySpec[1]
                        + " exited non-zero); verify the install dir is valid");
            }
            process.destroyForcibly();
            return version;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Toolchain probe interrupted", e);
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            if (!strict) {
                return null;
            }
            throw new IllegalArgumentException("Toolchain probe failed: " + e.getMessage(), e);
        }
    }

    /**
     * Probes the version on a build machine (SSH): runs {@code {homePath}/bin/{binary} version args} and
     * takes the first non-empty line.
     * <p>
     * homePath has already passed the character whitelist (no quotes/semicolons/$); it is still wrapped in
     * single quotes here for isolation
     */
    public static String probeRemote(SshExecutor sshExecutor, DeployServer server, String plainCredential,
                                     String type, String homePath) {
        return probeRemote(sshExecutor, server, plainCredential, type, homePath, null);
    }

    /**
     * Probes the version on a build machine (SSH) with an optional env-var prefix (e.g. the machine's
     * registered JDK toolchain exporting JAVA_HOME)
     */
    public static String probeRemote(SshExecutor sshExecutor, DeployServer server, String plainCredential,
                                     String type, String homePath, String envPrefix) {
        String[] binarySpec = TYPE_BINARIES.get(type);
        if (binarySpec == null) {
            throw new IllegalArgumentException("Unsupported toolchain type: " + type);
        }
        String home = homePath.trim().replaceAll("/+$", "");
        List<String> lines = new ArrayList<>();
        int exit;
        try {
            exit = sshExecutor.executeOnce(server, plainCredential,
                    buildRemoteCommand(binarySpec, home, envPrefix), lines::add);
        } catch (Exception e) {
            throw new IllegalStateException("SSH execution failed on build machine (" + server.getName() + "): " + e.getMessage(), e);
        }
        if (exit != 0) {
            // Surface the tool's own first error line (e.g. Maven's JAVA_HOME error): a vague
            // "executable not found" misleads troubleshooting
            String output = lines.stream()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("[stderr]"))
                    .findFirst()
                    .orElse(null);
            String detail = output == null ? "" : ", output: " + output;
            throw new IllegalArgumentException("Running " + remoteBinaryPath(home, binarySpec[0]) + " "
                    + binarySpec[1] + " on build machine " + server.getName()
                    + " failed (exit code " + exit + detail + "); verify the install home dir and the machine's runtime env");
        }
        return lines.stream()
                .map(String::trim)
                .filter(line -> !line.isEmpty() && !line.startsWith("[stderr]"))
                .findFirst()
                .orElse(null);
    }

    /**
     * Builds the remote probe command, branching on the install home's path shape:
     * <ul>
     *   <li>Linux/macOS (POSIX absolute path): single-quoted + head for the first line; a non-null envPrefix
     *       is prepended (SSH remote commands run a non-interactive shell that skips ~/.bashrc, so
     *       Maven/Gradle's JAVA_HOME dependency must be prepended explicitly)</li>
     *   <li>Windows (drive-letter path): {@code cmd /c ""{home}\\bin\\{binary}" {arg} 2>&1"};
     *       Windows OpenSSH's default shell is usually cmd, and java.exe / mvn.cmd resolve via PATHEXT;
     *       java -version prints to stderr, so 2>&1 merges it and the first non-empty line is taken;
     *       envPrefix (set "JAVA_HOME=..."&&) goes before cmd /c</li>
     * </ul>
     */
    static String buildRemoteCommand(String[] binarySpec, String home) {
        return buildRemoteCommand(binarySpec, home, null);
    }

    static String buildRemoteCommand(String[] binarySpec, String home, String envPrefix) {
        String trimmed = home.trim().replaceAll("/+$", "");
        if (LocalShell.isWindowsStylePath(trimmed)) {
            String winHome = trimmed.replace('/', '\\');
            String prefix = envPrefix == null ? "" : envPrefix;
            return prefix + "cmd /c \"\"" + winHome + "\\bin\\" + binarySpec[0] + "\" " + binarySpec[1] + " 2>&1\"";
        }
        // No head pipe: the pipe would turn the exit code into head's 0, swallowing tool failures (e.g.
        // Maven missing JAVA_HOME) and returning their error text as the version (false success); exit code
        // and output are judged on the probeRemote side
        String probe = "'" + trimmed + "/bin/" + binarySpec[0] + "' " + binarySpec[1] + " 2>&1";
        return envPrefix == null ? probe : envPrefix + probe;
    }

    /** Binary path display for error messages: separator matches the install home's path shape */
    private static String remoteBinaryPath(String home, String binary) {
        if (LocalShell.isWindowsStylePath(home)) {
            return home.replace('/', '\\') + "\\bin\\" + binary;
        }
        return home + "/bin/" + binary;
    }
}
