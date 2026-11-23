package com.dockyard.server.module.server.service;

import lombok.AllArgsConstructor;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import lombok.Data;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Build environment detection service
 * <p>
 * Checks whether the required tools are available on the platform host (image build machine) or a
 * given build machine: the host runs version commands as local processes (no SSH), build machines
 * run the same commands over SSH; results feed the pre-deploy environment self-check.
 */
@Slf4j
@Service
public class HostEnvironmentService {

    /** Per-command check timeout (seconds) */
    private static final int CHECK_TIMEOUT_SECONDS = 10;

    @Autowired
    private DeployServerManager serverManager;

    @Autowired
    private SshExecutor sshExecutor;

    /** Check items: name → version query command */
    private static final Map<String, String[]> CHECK_COMMANDS = new LinkedHashMap<>();

    static {
        CHECK_COMMANDS.put("docker", new String[]{"docker", "--version"});
        CHECK_COMMANDS.put("dockerCompose", new String[]{"docker", "compose", "version"});
        CHECK_COMMANDS.put("git", new String[]{"git", "--version"});
    }

    /**
     * Detects the build environment: checks the platform host when serverId is null or points to the built-in local record, otherwise the build machine over SSH
     *
     * @return key: docker / dockerCompose / git, value: install status and version info
     */
    public Map<String, EnvItem> checkEnv(Long serverId) {
        if (serverId == null || serverManager.isLocal(serverId)) {
            return checkLocal();
        }
        return checkRemote(serverId);
    }

    /**
     * Detects the platform host's base build environment
     */
    private Map<String, EnvItem> checkLocal() {
        Map<String, EnvItem> result = new LinkedHashMap<>();
        CHECK_COMMANDS.forEach((key, command) -> result.put(key, runCheck(command)));
        // Execution shell: Windows probes Git Bash; when falling back to cmd.exe, local pre-checks/deploys are unavailable (POSIX commands cannot run)
        result.put("shell", checkShell());
        return result;
    }

    /**
     * Detects the build machine's base build environment (same version commands over SSH; the shell item reads the remote login shell)
     */
    private Map<String, EnvItem> checkRemote(Long serverId) {
        DeployServerManager.ServerWithCredential sw = serverManager.loadWithCredential(serverId);
        if (sw == null) {
            throw new IllegalArgumentException("Server does not exist: " + serverId);
        }
        DeployServer server = sw.server();
        Map<String, EnvItem> result = new LinkedHashMap<>();
        for (Map.Entry<String, String[]> entry : CHECK_COMMANDS.entrySet()) {
            result.put(entry.getKey(), runRemoteCheck(server, sw.plainCredential(),
                    String.join(" ", entry.getValue())));
        }
        result.put("shell", runRemoteCheck(server, sw.plainCredential(), "echo $SHELL"));
        return result;
    }

    /**
     * Runs one check command over SSH (fixed whitelist command, no injection risk); non-zero exit means not installed
     */
    private EnvItem runRemoteCheck(DeployServer server, String plainCredential, String command) {
        List<String> lines = new java.util.ArrayList<>();
        try {
            int exit = sshExecutor.executeOnce(server, plainCredential, command, lines::add);
            if (exit != 0) {
                return new EnvItem(false, null);
            }
            return lines.stream()
                    .map(String::trim)
                    .filter(line -> !line.isEmpty() && !line.startsWith("[stderr]"))
                    .findFirst()
                    .map(version -> new EnvItem(true, version))
                    .orElse(new EnvItem(false, null));
        } catch (Exception e) {
            log.warn("Build machine environment check failed: {} @ {} - {}", command, server.getName(), e.getMessage());
            // Execution exceptions like SSH failures: the whole check is unavailable; rethrow for the request layer to surface
            throw new IllegalStateException("Environment detection failed on build machine " + server.getName() + ": " + e.getMessage(), e);
        }
    }

    /**
     * Detects the local execution shell: Windows probes Git Bash (probe result is process-cached;
     * restart the service after installing Git to re-probe). Falling back to cmd.exe means POSIX
     * commands cannot run and local pre-checks/deploys are unavailable; Linux/macOS use /bin/bash
     */
    private EnvItem checkShell() {
        try {
            String shell = LocalShell.shell();
            if (shell != null) {
                return new EnvItem(true, shell);
            }
            return new EnvItem(false, "Git Bash not found (falling back to cmd.exe); local pre-checks/deploys are unavailable. "
                    + "Install Git for Windows or point the DEPLOY_SHELL environment variable to bash.exe, then restart the service");
        } catch (Exception e) {
            return new EnvItem(false, e.getMessage());
        }
    }

    /**
     * Runs one check command as a local process (no shell injection risk: args are an array of fixed whitelist commands)
     */
    private EnvItem runCheck(String[] command) {
        try {
            ProcessBuilder pb = new ProcessBuilder(command);
            pb.redirectErrorStream(true);
            Process process = pb.start();
            boolean finished = process.waitFor(CHECK_TIMEOUT_SECONDS, TimeUnit.SECONDS);
            if (!finished) {
                process.destroyForcibly();
                return new EnvItem(false, "check timed out");
            }
            String output = new String(process.getInputStream().readAllBytes(), StandardCharsets.UTF_8).trim();
            if (process.exitValue() == 0 && !output.isEmpty()) {
                return new EnvItem(true, output.split("\n")[0].trim());
            }
            return new EnvItem(false, null);
        } catch (Exception e) {
            log.warn("Host environment check failed: {}", String.join(" ", command), e);
            return new EnvItem(false, e.getMessage());
        }
    }

    /**
     * Single check result
     */
    @Data
    @AllArgsConstructor
    public static class EnvItem {
        /** Whether installed (command executed successfully) */
        private boolean installed;
        /** Version info (null when not installed; the error message on exceptions) */
        private String version;
    }
}
