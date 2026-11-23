package com.dockyard.server.ssh;

import lombok.extern.slf4j.Slf4j;

import java.io.File;
import java.io.InputStream;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Shell adapter for the local (build) machine so the same command runs on both Linux and Windows.
 * <ul>
 *   <li>Linux/macOS: {@code /bin/bash -c}, falling back to {@code /bin/sh -c} when missing</li>
 *   <li>Windows: Git Bash preferred (keeps bash semantics, consistent with how pipeline commands
 *       are written), falling back to {@code cmd.exe /d /c} when not installed; the WSL bash shim
 *       must not be used - its path conversion and missing /bin/bash break commands entirely</li>
 *   <li>Environment variable {@code DEPLOY_SHELL}: an absolute shell path forces that shell;
 *       {@code cmd} forces cmd.exe</li>
 *   <li>Environment variable {@code DEPLOY_OUTPUT_CHARSET}: overrides the fallback charset used
 *       when strict UTF-8 decoding fails; docker-like commands inject MSYS_NO_PATHCONV etc. so
 *       container path arguments are not rewritten (see {@link #childEnvOf})</li>
 * </ul>
 */
@Slf4j
public final class LocalShell {

    /** When DEPLOY_SHELL holds this value, cmd.exe is forced (meaningful on Windows only) */
    public static final String SHELL_CMD = "cmd";

    private static final String ENV_SHELL = "DEPLOY_SHELL";
    private static final String ENV_OUTPUT_CHARSET = "DEPLOY_OUTPUT_CHARSET";

    private static final boolean WINDOWS =
            System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");

    /** Probe cache: null = not probed yet, empty string = use cmd.exe */
    private static volatile String cachedShell;

    private LocalShell() {
    }

    public static boolean isWindows() {
        return WINDOWS;
    }

    /**
     * The shell executable actually used to run commands; returning null means cmd.exe.
     */
    public static String shell() {
        String override = trimToNull(System.getenv(ENV_SHELL));
        if (override != null) {
            if (SHELL_CMD.equalsIgnoreCase(override)) {
                return null;
            }
            if (!new File(override).canExecute()) {
                throw new IllegalStateException(ENV_SHELL + " does not point to an executable shell: " + override);
            }
            return override;
        }
        if (!WINDOWS) {
            String bash = firstExecutable("/bin/bash", "/bin/sh");
            return bash == null ? "/bin/sh" : bash;
        }
        String cached = cachedShell;
        if (cached == null) {
            String detected = detectWindowsBash();
            cached = detected == null ? "" : detected;
            cachedShell = cached;
            if (detected == null) {
                log.warn("No Git Bash found on this Windows host; commands will run under cmd.exe and"
                        + " POSIX syntax in pipelines (mkdir -p, if [ -d ], export, ...) may fail."
                        + " Installing Git for Windows is recommended");
            } else {
                log.info("Local (Windows) command shell: {}", detected);
            }
        }
        return cached.isEmpty() ? null : cached;
    }

    /**
     * Whether commands run under cmd.exe semantics (affects generation of shell-specific
     * commands such as directory deletion).
     */
    public static boolean isCmdMode() {
        return shell() == null;
    }

    /**
     * Builds ProcessBuilder command arguments.
     */
    public static List<String> commandOf(String command) {
        String shell = shell();
        if (shell != null) {
            return List.of(shell, "-c", normalizeWindowsPaths(command));
        }
        return List.of("cmd.exe", "/d", "/c", command);
    }

    /** Matches Windows drive-letter absolute paths (e.g. D:\workspace, or D:\ws inside a -v argument) */
    private static final Pattern WIN_DRIVE_PATH =
            Pattern.compile("([A-Za-z]):(?:\\\\[^\\\\;&|<>\"']+)+");

    /**
     * Under bash mode, rewrites the backslashes of Windows drive paths in the command to forward
     * slashes: bash treats unquoted backslashes as escapes and swallows them
     * (cd D:\GitHub becomes cd D:GitHub), while MSYS and native Windows programs (docker, java,
     * ...) all accept the D:/xxx form. Only paths starting with a drive letter are matched, so
     * other backslash escapes in the command are untouched; cmd mode is not processed.
     */
    public static String normalizeWindowsPaths(String command) {
        if (command == null || command.indexOf(':') < 0) {
            return command;
        }
        Matcher matcher = WIN_DRIVE_PATH.matcher(command);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            matcher.appendReplacement(sb, Matcher.quoteReplacement(matcher.group().replace('\\', '/')));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * Line-by-line adaptive decoding: strict UTF-8 first, falling back to the local charset when
     * a byte sequence cannot be mapped.
     * <p>
     * In mixed-encoding scenarios (Git Bash emits UTF-8 while child JVMs / native programs on
     * Chinese Windows emit GBK, e.g. a Maven child JVM printing "Error: Could not find or load
     * main class"), a single charset always garbles one side; per-line probing restores both
     * encodings correctly.
     */
    public static String decodeLine(byte[] raw) {
        String utf8 = strictDecode(raw, StandardCharsets.UTF_8);
        if (utf8 != null) {
            return utf8;
        }
        String fallback = strictDecode(raw, fallbackCharset());
        // Even the fallback charset cannot decode it (e.g. binary noise): ISO-8859-1 single-byte
        // last resort guarantees no byte is lost
        return fallback != null ? fallback : new String(raw, StandardCharsets.ISO_8859_1);
    }

    /** Fallback charset when strict UTF-8 decoding fails: DEPLOY_OUTPUT_CHARSET overrides, otherwise the system native encoding */
    private static Charset fallbackCharset() {
        String override = trimToNull(System.getenv(ENV_OUTPUT_CHARSET));
        if (override != null) {
            try {
                return Charset.forName(override);
            } catch (Exception e) {
                log.warn("Charset configured via {} is invalid, using the default: {}", ENV_OUTPUT_CHARSET, override);
            }
        }
        String nativeEncoding = System.getProperty("native.encoding");
        if (nativeEncoding != null) {
            try {
                return Charset.forName(nativeEncoding);
            } catch (Exception ignored) {
                // Fall back to GBK when the local encoding name is invalid
            }
        }
        return Charset.forName("GBK");
    }

    /** Strict decoding: returns null when any byte cannot be mapped (unlike the default U+FFFD replacement) */
    private static String strictDecode(byte[] bytes, Charset charset) {
        try {
            CharsetDecoder decoder = charset.newDecoder()
                    .onMalformedInput(CodingErrorAction.REPORT)
                    .onUnmappableCharacter(CodingErrorAction.REPORT);
            return decoder.decode(ByteBuffer.wrap(bytes)).toString();
        } catch (CharacterCodingException e) {
            return null;
        }
    }

    /**
     * Base child-process environment variables (precisely scoped per command).
     * <p>
     * Docker-like commands need MSYS POSIX-argument auto-conversion disabled, otherwise container
     * path/mount arguments (e.g. {@code -v D:\ws:/ws}, {@code -w /ws}) are converted into Windows
     * local paths and mounts fail. Other commands must keep the conversion: launcher scripts of
     * JVM toolchains such as mvn pass a POSIX-shaped classpath ({@code /d/...}) to java.exe and
     * rely on conversion to restore Windows paths; disabling it globally causes
     * ClassNotFoundException: Launcher.
     */
    public static Map<String, String> childEnvOf(String command) {
        if (!WINDOWS || isCmdMode() || !isDockerCommand(command)) {
            return Map.of();
        }
        return Map.of("MSYS_NO_PATHCONV", "1", "MSYS2_ARG_CONV_EXCL", "*");
    }

    /**
     * Whether this is a docker-like command (composite forms supported: cd xxx && docker build,
     * echo pw | docker login, ...).
     */
    public static boolean isDockerCommand(String command) {
        if (command == null) {
            return false;
        }
        for (String seg : command.split("&&|\\|\\||;|\\|")) {
            String s = seg.trim();
            if (s.startsWith("docker ") || s.startsWith("docker-")) {
                return true;
            }
        }
        return false;
    }

    /**
     * Core-tools directory prefix to prepend to the child PATH under Git Bash mode (Windows
     * form, with trailing separator).
     * <p>
     * bash scripts (mvnd/mvn launchers, etc.) depend on core tools such as uname/dirname/tr,
     * which live under usr/bin of the Git installation; the Windows PATH usually contains only
     * {Git}\cmd, so deriving bash.exe non-interactively leaves the child without these tools,
     * and the script cannot compute M2_HOME/classpath, failing with "command not found" and
     * ClassNotFoundException. An interactive Git Bash adds usr/bin to PATH itself; non-interactive
     * derivation must prepend it manually. Returns an empty string in cmd mode or on non-Windows.
     */
    public static String bashCorePathPrefix() {
        if (!WINDOWS) {
            return "";
        }
        String shell = shell();
        if (shell == null) {
            return "";
        }
        File dir = new File(shell).getParentFile();
        // bash.exe may live in {Git}/bin or {Git}/usr/bin; normalize to the Git installation root
        File gitRoot = dir != null && "usr".equalsIgnoreCase(dir.getName())
                ? dir.getParentFile()
                : dir == null ? null : dir.getParentFile();
        if (gitRoot == null) {
            return "";
        }
        StringBuilder prefix = new StringBuilder();
        for (String sub : new String[]{"usr\\bin", "mingw64\\bin"}) {
            File toolDir = new File(gitRoot, sub);
            if (toolDir.isDirectory()) {
                prefix.append(toolDir.getPath()).append(File.pathSeparator);
            }
        }
        return prefix.toString();
    }

    /**
     * Builds the recursive directory-deletion command (per the current shell semantics).
     */
    public static String deleteRecursivelyCommand(String path) {
        if (isCmdMode()) {
            return "rmdir /s /q " + cmdQuote(path);
        }
        return "rm -rf " + posixQuote(path);
    }

    /**
     * The quoting style is decided by "who consumes this command", not by "how the path looks":
     * <ul>
     *   <li>Non-Windows drive paths (POSIX form, covering remote Linux build machines and a local
     *       Linux host): always single quotes - remote commands are always consumed by Linux
     *       bash, where single quotes are the safest</li>
     *   <li>Windows drive paths can only occur locally (remote build machines are always Linux),
     *       so the local shell semantics decide: cmd.exe uses double quotes; Git Bash must use
     *       single quotes - Java-to-MSYS argument passing splits double quotes inside the -c
     *       script and truncates all following arguments (in practice docker lost the image name
     *       and failed with 'docker run' requires at least 1 argument)</li>
     * </ul>
     */
    public static String quote(String path) {
        if (!isWindowsStylePath(path)) {
            return posixQuote(path);
        }
        return isCmdMode() ? cmdQuote(path) : posixQuote(path);
    }

    /**
     * POSIX single-quote wrapping: embedded single quotes are escaped with '\'' (close the
     * current string + escaped quote + reopen). No variable expansion happens inside single
     * quotes - the only literal form that preserves spaces as well as $ ` \.
     */
    public static String posixQuote(String value) {
        if (!value.contains("'")) {
            return "'" + value + "'";
        }
        return "'" + value.replace("'", "'\\''") + "'";
    }

    /**
     * cmd.exe double-quote wrapping: cmd has no reliable quote escaping, so a value containing
     * quotes or newlines must be rejected - forcibly assembling it would produce a command with
     * entirely different semantics; failing loudly is more useful than running it.
     */
    public static String cmdQuote(String value) {
        if (value.indexOf('"') >= 0 || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0) {
            throw new IllegalArgumentException("Value contains quotes or newlines and cannot be safely quoted under cmd semantics: " + value);
        }
        return "\"" + value + "\"";
    }

    /**
     * Quotes a single argument per the current shell semantics: cmd.exe uses double quotes (cmd
     * does not recognize single quotes; they would be treated as literals, splitting the argument
     * and losing docker's image argument), POSIX shells (Git Bash/Linux) use single quotes
     * (preserving literals such as $ ` \).
     */
    public static String quoteArg(String value) {
        return isCmdMode() ? cmdQuote(value) : posixQuote(value);
    }

    /**
     * Null-device path (for discarding output, e.g. curl -o): NUL under cmd semantics,
     * /dev/null under POSIX shells (Git Bash/Linux).
     */
    public static String devNull() {
        return isCmdMode() ? "NUL" : "/dev/null";
    }

    /**
     * Path-shape check (independent of the running platform): whether the path is a Windows
     * drive-letter absolute path (D:\tools or forward-slash D:/tools). Used to branch command
     * syntax by "the path shape of the target machine" (e.g. a remote Windows build machine)
     * instead of by the local platform.
     */
    public static boolean isWindowsStylePath(String path) {
        return path != null && path.matches("^[A-Za-z]:[\\\\/].+");
    }

    /**
     * Whether the path is an absolute host path (Linux: starts with /; Windows: drive:\ or drive:/).
     */
    public static boolean isAbsoluteLocalPath(String path) {
        if (path == null || path.isBlank()) {
            return false;
        }
        if (WINDOWS) {
            return path.matches("^[A-Za-z]:[\\\\/].+");
        }
        return path.startsWith("/");
    }

    /**
     * Candidate executable paths for a toolchain binary (Windows needs .exe/.cmd suffixes, and
     * Node distributions place node.exe in the root directory).
     */
    public static List<String> toolCandidates(String homePath, String binary) {
        List<String> candidates = new ArrayList<>();
        File home = new File(homePath);
        File bin = new File(home, "bin");
        if (WINDOWS) {
            candidates.add(new File(bin, binary + ".exe").getPath());
            candidates.add(new File(bin, binary + ".cmd").getPath());
            candidates.add(new File(bin, binary + ".bat").getPath());
            candidates.add(new File(home, binary + ".exe").getPath());
        } else {
            candidates.add(new File(bin, binary).getPath());
        }
        return candidates;
    }

    /**
     * Display formatting for toolchain home directories: normalized to an absolute path spelling
     * (backslashes on Windows, forward slashes on Linux).
     */
    public static String normalizeHomePath(String homePath) {
        String normalized = homePath.trim().replace('\\', '/');
        while (normalized.length() > 3 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        return WINDOWS ? normalized.replace('/', '\\') : normalized;
    }

    /** HKLM system-level environment registry key; HKCU is the user level */
    private static final String REG_HKLM_ENV =
            "HKLM\\SYSTEM\\CurrentControlSet\\Control\\Session Manager\\Environment";
    private static final String REG_HKCU_ENV = "HKCU\\Environment";

    /**
     * Windows-only: reads an environment variable from the registry (Machine first, then User).
     * <p>
     * Service/platform processes inherit environment variables at startup; later GUI changes to
     * JAVA_HOME etc. are visible only to new terminals, and System.getenv inside the process
     * keeps returning the old value - the registry is the source of truth for Windows environment
     * variables, so local probing needs this fallback.
     */
    public static String registryEnv(String name) {
        if (!WINDOWS) {
            return null;
        }
        String value = regQuery(REG_HKLM_ENV, name);
        if (value == null) {
            value = regQuery(REG_HKCU_ENV, name);
        }
        return expandPercent(value);
    }

    /**
     * Windows-only: the registry PATH (Machine + User merged, blank segments removed); null when
     * unreadable.
     */
    public static String registryPath() {
        if (!WINDOWS) {
            return null;
        }
        List<String> parts = new ArrayList<>();
        for (String key : new String[]{REG_HKLM_ENV, REG_HKCU_ENV}) {
            String value = trimToNull(expandPercent(regQuery(key, "PATH")));
            if (value != null) {
                parts.add(value);
            }
        }
        return parts.isEmpty() ? null : String.join(File.pathSeparator, parts);
    }

    /** reg.exe query for a single value; returns null when the key/value is missing, on timeout or on error (probe fallback path, must never affect the main flow) */
    private static String regQuery(String key, String name) {
        try {
            Process process = new ProcessBuilder("reg", "query", key, "/v", name)
                    .redirectErrorStream(true).start();
            String output;
            try (InputStream in = process.getInputStream()) {
                output = new String(in.readAllBytes(), fallbackCharset());
            }
            if (!process.waitFor(5, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return null;
            }
            for (String line : output.split("\\R")) {
                String trimmed = line.trim();
                // Output format: "    NAME    REG_SZ    value" (%VAR% of REG_EXPAND_SZ is expanded by expandPercent)
                if (!trimmed.regionMatches(true, 0, name, 0, name.length())) {
                    continue;
                }
                String rest = trimmed.substring(name.length()).trim();
                if (!rest.startsWith("REG_")) {
                    continue;
                }
                int space = rest.indexOf(' ');
                if (space < 0) {
                    return null;
                }
                String value = trimToNull(rest.substring(space));
                return value;
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (Exception e) {
            log.debug("Failed to read environment variable from the registry: {} {}", key, name, e);
        }
        return null;
    }

    /** Manual expansion of %VAR% in REG_EXPAND_SZ values (resolve as much as the process environment allows; unresolved parts stay as-is) */
    private static String expandPercent(String value) {
        if (value == null || !value.contains("%")) {
            return value;
        }
        Matcher matcher = Pattern.compile("%([^%]+)%").matcher(value);
        StringBuilder sb = new StringBuilder();
        while (matcher.find()) {
            String repl = trimToNull(System.getenv(matcher.group(1)));
            matcher.appendReplacement(sb, Matcher.quoteReplacement(repl == null ? matcher.group() : repl));
        }
        matcher.appendTail(sb);
        return sb.toString();
    }

    /**
     * Returns the first candidate toolchain executable that exists and is runnable; null when
     * none is usable.
     */
    public static String resolveToolExecutable(String homePath, String binary) {
        for (String candidate : toolCandidates(homePath, binary)) {
            if (new File(candidate).canExecute()) {
                return candidate;
            }
        }
        return null;
    }

    /** Windows: locates Git Bash (a bash on PATH is the WSL shim and must not be used directly) */
    private static String detectWindowsBash() {
        List<String> paths = new ArrayList<>();
        for (String envName : new String[]{"ProgramFiles", "ProgramFiles(x86)", "ProgramW6432"}) {
            String value = trimToNull(System.getenv(envName));
            if (value != null) {
                paths.add(value + "\\Git\\bin\\bash.exe");
            }
        }
        String localAppData = trimToNull(System.getenv("LOCALAPPDATA"));
        if (localAppData != null) {
            paths.add(localAppData + "\\Programs\\Git\\bin\\bash.exe");
        }
        paths.add("C:\\Program Files\\Git\\bin\\bash.exe");
        String fromEnv = firstExecutable(paths.toArray(new String[0]));
        if (fromEnv != null) {
            return fromEnv;
        }
        // Git installed in a non-standard directory: locate the Git root via git.exe on PATH
        return detectBashFromGitOnPath();
    }

    /**
     * Walks PATH to locate git.exe (excluding Microsoft Store / WSL shims) and derives bash.exe
     * from the same installation directory.
     */
    private static String detectBashFromGitOnPath() {
        String envPath = trimToNull(System.getenv("PATH"));
        if (envPath == null) {
            return null;
        }
        List<String> candidates = new ArrayList<>();
        for (String dir : envPath.split(File.pathSeparator)) {
            String lower = dir.toLowerCase(Locale.ROOT);
            if (lower.contains("windowsapps") || lower.contains("\\wsl\\") || lower.endsWith("\\syshandlersvc")) {
                continue;
            }
            File git = new File(dir, "git.exe");
            if (!git.isFile()) {
                continue;
            }
            // git.exe usually lives in {Git}\cmd or {Git}\bin; two levels up is the installation root
            File root = git.getParentFile() == null ? null : git.getParentFile().getParentFile();
            if (root == null) {
                continue;
            }
            candidates.add(new File(new File(root, "bin"), "bash.exe").getPath());
            candidates.add(new File(new File(root, "usr\\bin"), "bash.exe").getPath());
        }
        return firstExecutable(candidates.toArray(new String[0]));
    }

    private static String firstExecutable(String... paths) {
        return Arrays.stream(paths).filter(path -> new File(path).canExecute()).findFirst().orElse(null);
    }

    private static String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }
}
