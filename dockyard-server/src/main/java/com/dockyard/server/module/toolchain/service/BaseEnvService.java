package com.dockyard.server.module.toolchain.service;

import com.dockyard.server.common.ContainerDetector;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.dto.req.BaseEnvInstallReq;
import com.dockyard.server.domain.dto.resp.BaseEnvItemResp;
import com.dockyard.server.domain.dto.resp.BaseEnvMachineResp;
import com.dockyard.server.domain.dto.resp.BaseEnvStatusResp;
import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.jcraft.jsch.Session;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

/**
 * Base environment detection and one-click install (Git / Docker / Docker Compose / Git Bash and other
 * runtime tools)
 * <p>
 * Unlike build toolchains (JDK/Maven multi-version instances injected per step), runtime tools are global
 * singletons on a machine:
 * <ul>
 *   <li>Detection: the platform host runs version commands directly; build machines go through one SSH
 *       session covering everything</li>
 *   <li>One-click install: platform host only + a package manager present (winget/apt/dnf/yum/brew) + tools
 *       that are not Docker-class; complex installs like Docker (needs Docker Desktop/WSL2 on Windows) fall
 *       back to the install guide</li>
 *   <li>Installs run asynchronously in the background (winget takes minutes); the front end polls the status</li>
 * </ul>
 */
@Slf4j
@Service
public class BaseEnvService {

    /** Detectable base-env item keys (this order is the front-end display order) */
    public static final List<String> KEYS = List.of("git", "docker", "compose", "gitbash");

    /** Keys installable online: Git Bash ships with Git for Windows, so it is equivalent to git */
    private static final Set<String> INSTALLABLE_KEYS = Set.of("git", "gitbash");

    /** Per-probe-command timeout (seconds) */
    private static final int PROBE_TIMEOUT_SECONDS = 12;

    /** Local install-command timeout (seconds): winget has to download the installer */
    private static final int INSTALL_TIMEOUT_SECONDS = 600;

    /** Install command (Windows: winget silently installs Git for Windows, Git Bash included) */
    private static final String INSTALL_GIT_WINDOWS =
            "winget install --id Git.Git -e --silent --accept-package-agreements --accept-source-agreements";
    private static final String INSTALL_GIT_MACOS = "brew install git";

    private static final String GUIDE_GIT_WINDOWS = "https://git-scm.com/download/win";
    private static final String GUIDE_GIT_UNIX = "https://git-scm.com/download/linux";
    private static final String GUIDE_DOCKER_WINDOWS =
            "https://docs.docker.com/desktop/setup/install/windows-install/";
    private static final String GUIDE_DOCKER_MACOS =
            "https://docs.docker.com/desktop/setup/install/mac-install/";
    private static final String GUIDE_DOCKER_LINUX = "https://docs.docker.com/engine/install/";
    private static final String GUIDE_COMPOSE_LINUX = "https://docs.docker.com/compose/install/linux/";
    private static final String GUIDE_COMPOSE_GENERIC = "https://docs.docker.com/compose/install/";

    /** Max version-line length kept (guards against freak output blowing up the response) */
    private static final int VERSION_MAX_LENGTH = 120;

    @Autowired
    private DeployServerManager serverManager;

    @Autowired
    private DeployServerRepository deployServerRepository;

    @Autowired
    private SshExecutor sshExecutor;

    /** Install tasks run serially (only one install at a time) */
    private final ExecutorService installExecutor = Executors.newSingleThreadExecutor(runnable -> {
        Thread thread = new Thread(runnable, "base-env-install");
        thread.setDaemon(true);
        return thread;
    });

    @PreDestroy
    public void shutdownInstallExecutor() {
        installExecutor.shutdownNow();
    }

    /** Snapshot of the latest install status (one task per machine, overwritten on update) */
    private volatile InstallState installState;

    /**
     * Install status
     */
    private record InstallState(String key, String status, String message) {
    }

    /**
     * Local command execution result
     */
    private record ExecResult(int exit, List<String> lines) {
    }

    /**
     * Detects the base environment (probes locally when serverId is the platform-host is_local=1 record or
     * null; otherwise probes the build machine over SSH)
     */
    public List<BaseEnvItemResp> detect(Long serverId) {
        boolean local = serverId == null || serverManager.isLocal(serverId);
        List<BaseEnvItemResp> result = local ? detectLocal() : detectRemote(serverId);
        log.info("Base environment detected: machine={} finished {} items", local ? "platform host" : "#" + serverId,
                result.size());
        return result;
    }

    /** Concurrency for parallel machine detection (SSH connections dominate; cap it to avoid loading the targets) */
    private static final int DETECT_ALL_PARALLELISM = 4;

    /**
     * Detects the base environment of every machine (platform host + enabled build machines, 4-way concurrency;
     * one machine's failure does not affect the others)
     * <p>
     * Powers the health-card overview: fetch every machine's four tool statuses and SSH reachability in one call
     */
    public List<BaseEnvMachineResp> detectAll() {
        List<MachineProbe> probes = new ArrayList<>();
        // Platform-host health card: shown only when the is_local=1 built-in record exists, probed locally by its
        // real ID (no SSH); without the record the platform host is considered absent and no card is shown
        // (consistent with the toolchain page's machine linkage)
        DeployServer local = serverManager.findLocal();
        if (local != null) {
            probes.add(new MachineProbe(local.getId(), local.getName(), true));
        }
        LambdaQueryWrapper<DeployServer> wrapper = new LambdaQueryWrapper<>();
        wrapper.in(DeployServer::getRole, "builder", "both")
                .eq(DeployServer::getStatus, 1)
                // Exclude the built-in local record (is_local=1): the platform-host card above already covers it,
                // otherwise a containerized deployment would SSH 127.0.0.1 against the local record and misreport "SSH unreachable"
                .and(w -> w.isNull(DeployServer::getIsLocal).or().ne(DeployServer::getIsLocal, 1))
                .orderByAsc(DeployServer::getId);
        for (DeployServer server : deployServerRepository.selectList(wrapper)) {
            probes.add(new MachineProbe(server.getId(), server.getName(), false));
        }

        ExecutorService pool = Executors.newFixedThreadPool(
                Math.min(probes.size(), DETECT_ALL_PARALLELISM), r -> {
                    Thread thread = new Thread(r, "base-env-detect");
                    thread.setDaemon(true);
                    return thread;
                });
        List<Future<BaseEnvMachineResp>> futures = new ArrayList<>();
        try {
            for (MachineProbe probe : probes) {
                futures.add(pool.submit(() -> probeMachine(probe)));
            }
            List<BaseEnvMachineResp> result = new ArrayList<>();
            for (int i = 0; i < futures.size(); i++) {
                try {
                    result.add(futures.get(i).get());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    for (int j = i; j < futures.size(); j++) {
                        result.add(probeFailed(probes.get(j), "Detection interrupted"));
                    }
                    break;
                } catch (Exception e) {
                    // probeMachine swallows business exceptions, so reaching here means the task itself blew up.
                    // Only InterruptedException may set the interrupt flag — setting it for ExecutionException
                    // would leak the interruption into later JDBC/HTTP work, and silently dropping a row would
                    // make the front end think the machine does not exist
                    result.add(probeFailed(probes.get(i), e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage()));
                }
            }
            log.info("Base environment detection across machines finished: {} machines", result.size());
            return result;
        } finally {
            pool.shutdownNow();
        }
    }

    /** Target of a per-machine detection */
    private record MachineProbe(Long serverId, String serverName, boolean isLocal) {
    }

    /** Failure-entry fallback: mirrors probeMachine's failure branch so no machine row goes missing */
    private BaseEnvMachineResp probeFailed(MachineProbe probe, String error) {
        return BaseEnvMachineResp.builder()
                .serverId(probe.serverId())
                .serverName(probe.serverName())
                .isLocal(probe.isLocal())
                .os("unknown")
                .error(error)
                .items(List.of())
                .build();
    }

    /**
     * Single-machine detection: exceptions become the error field (SSH unreachable etc. do not affect other machines)
     */
    private BaseEnvMachineResp probeMachine(MachineProbe probe) {
        Boolean inContainer = probe.isLocal() && ContainerDetector.isInContainer() ? Boolean.TRUE : null;
        try {
            List<BaseEnvItemResp> items = probe.isLocal() ? detectLocal() : detectRemote(probe.serverId());
            String os = items.isEmpty() ? "unknown" : items.get(0).getOs();
            return BaseEnvMachineResp.builder()
                    .serverId(probe.serverId())
                    .serverName(probe.serverName())
                    .isLocal(probe.isLocal())
                    .inContainer(inContainer)
                    .os(os)
                    .items(items)
                    .build();
        } catch (Exception e) {
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.warn("Base environment detection failed: machine={} - {}", probe.serverName(), error);
            return BaseEnvMachineResp.builder()
                    .serverId(probe.serverId())
                    .serverName(probe.serverName())
                    .isLocal(probe.isLocal())
                    .inContainer(inContainer)
                    .os("unknown")
                    .error(error)
                    .items(List.of())
                    .build();
        }
    }

    // ==================== Platform-host detection ====================

    private List<BaseEnvItemResp> detectLocal() {
        String os = localOs();
        boolean windows = "windows".equals(os);

        ExecResult git = runLocal("git --version", PROBE_TIMEOUT_SECONDS);
        boolean gitInstalled = git.exit() == 0;

        ExecResult docker = runLocal("docker --version", PROBE_TIMEOUT_SECONDS);
        boolean dockerInstalled = docker.exit() == 0;
        Boolean daemonOk = null;
        if (dockerInstalled) {
            daemonOk = runLocal("docker info > " + LocalShell.devNull() + " 2>&1",
                    PROBE_TIMEOUT_SECONDS).exit() == 0;
        }

        ExecResult composeV2 = runLocal("docker compose version", PROBE_TIMEOUT_SECONDS);
        String composeVersion = composeV2.exit() == 0 ? firstLine(composeV2) : null;
        if (composeVersion == null) {
            ExecResult composeV1 = runLocal("docker-compose --version", PROBE_TIMEOUT_SECONDS);
            if (composeV1.exit() == 0) {
                composeVersion = firstLine(composeV1);
            }
        }

        // On Windows, Git Bash reuses LocalShell's shell-detection cache; on Linux/macOS bash ships with the OS
        String bashVersion = null;
        if (windows) {
            if (LocalShell.shell() != null) {
                bashVersion = probeBash();
            }
        } else {
            bashVersion = probeBash();
        }
        boolean bashInstalled = bashVersion != null;

        boolean packageManager = hasLocalPackageManager();
        List<BaseEnvItemResp> result = new ArrayList<>();
        result.add(item("git", os, gitInstalled, firstLine(git), null,
                !gitInstalled && packageManager, installCommand("git", os),
                guideCommand("git", os), guideUrl("git", os)));
        result.add(item("docker", os, dockerInstalled, firstLine(docker), daemonOk,
                false, null, guideCommand("docker", os), guideUrl("docker", os)));
        result.add(item("compose", os, composeVersion != null, composeVersion, null,
                false, null, guideCommand("compose", os), guideUrl("compose", os)));
        result.add(item("gitbash", os, bashInstalled, bashVersion, null,
                windows && !bashInstalled && packageManager, installCommand("gitbash", os),
                guideCommand("gitbash", os), guideUrl("gitbash", os)));
        return result;
    }

    /**
     * Probes the bash version line (local)
     */
    private String probeBash() {
        ExecResult bash = runLocal("bash --version | head -n 1", PROBE_TIMEOUT_SECONDS);
        return bash.exit() == 0 ? firstLine(bash) : null;
    }

    /**
     * Whether a usable package manager exists locally (decides whether the one-click install button is shown)
     */
    private boolean hasLocalPackageManager() {
        String[] managers = LocalShell.isWindows() ? new String[]{"winget --version"}
                : new String[]{"command -v apt-get", "command -v dnf", "command -v yum", "command -v brew"};
        for (String command : managers) {
            if (runLocal(command, 8).exit() == 0) {
                return true;
            }
        }
        return false;
    }

    // ==================== Build-machine detection (SSH) ====================

    /**
     * Build-machine probe script (POSIX shell): one SSH session emits every result
     * <p>
     * Output protocol: OS|system / GIT|version line / DOCKER|version line / DAEMON|ok|down / COMPOSE|version line /
     * BASH|version line (an empty value means not installed); non-POSIX default shells (Windows build machines)
     * switch to {@link #WINDOWS_PROBE_SCRIPT}
     */
    private static final String REMOTE_PROBE_SCRIPT = String.join("\n",
            "OS=$(uname -s 2>/dev/null); echo \"OS|$OS\"",
            "if git --version >/dev/null 2>&1; then",
            "  git --version 2>&1 | head -n 1 | sed 's/^/GIT|/'",
            "else",
            "  echo 'GIT|'",
            "fi",
            "if docker --version >/dev/null 2>&1; then",
            "  docker --version 2>&1 | head -n 1 | sed 's/^/DOCKER|/'",
            "  if docker info >/dev/null 2>&1; then echo 'DAEMON|ok'; else echo 'DAEMON|down'; fi",
            "  if docker compose version >/dev/null 2>&1; then",
            "    docker compose version 2>&1 | head -n 1 | sed 's/^/COMPOSE|/'",
            "  elif command -v docker-compose >/dev/null 2>&1; then",
            "    docker-compose --version 2>&1 | head -n 1 | sed 's/^/COMPOSE|/'",
            "  else",
            "    echo 'COMPOSE|'",
            "  fi",
            "else",
            "  echo 'DOCKER|'",
            "  echo 'COMPOSE|'",
            "fi",
            "if bash --version >/dev/null 2>&1; then",
            "  bash --version 2>&1 | head -n 1 | sed 's/^/BASH|/'",
            "else",
            "  echo 'BASH|'",
            "fi");

    /**
     * Windows build-machine probe script (PowerShell, same output protocol as the POSIX script; the script is
     * passed via stdin, see {@link SshExecutor#powerShellInput})
     * <p>
     * On Windows build machines the POSIX script cannot even run uname and would report git/docker as not
     * installed (false negatives); the environment blind spot is the same as toolchain probing: the sshd session
     * inherits the service process's environment and lacks the user-level PATH, so the script first merges the
     * Machine/User PATH from the registry before locating executables (the registry is the source of truth for
     * Windows env vars). Git Bash does not rely on PATH (it is usually absent from the service process's PATH)
     * and is located by Git's conventional install dirs; the script body stays pure ASCII to avoid decoding ambiguity
     */
    private static final String WINDOWS_PROBE_SCRIPT = String.join("\n",
            "$ErrorActionPreference='SilentlyContinue'",
            // When output is redirected, powershell.exe writes in the local OEM code page while the Java side reads UTF-8 → switch to UTF-8 first
            "try { [Console]::OutputEncoding=[System.Text.Encoding]::UTF8 } catch {}",
            "$mp=[Environment]::GetEnvironmentVariable('PATH','Machine')",
            "$up=[Environment]::GetEnvironmentVariable('PATH','User')",
            "if ($mp -or $up) { $env:PATH = (@($mp,$up,$env:PATH) | Where-Object { $_ }) -join ';' }",
            "'OS|Windows'",
            "function Find-Exe([string]$name) {",
            "  Get-Command $name -CommandType Application -ErrorAction SilentlyContinue"
                    + " | Where-Object { $_.Source -notmatch '(?i)windowsapps|syshandlersvc' }"
                    + " | Select-Object -First 1 -ExpandProperty Source",
            "}",
            "function Get-Ver([string]$exe,[string[]]$av) {",
            // Some tools write version info to stderr: under EAP=SilentlyContinue the merged 2>&1 records are
            // dropped, so temporarily restore Continue during probing to recover the text; read the exit code right away
            "  $prevEAP=$ErrorActionPreference; $ErrorActionPreference='Continue'",
            "  $out=@(& $exe $av 2>&1 | ForEach-Object { \"$_\" })",
            "  $rc=$LASTEXITCODE",
            "  $ErrorActionPreference=$prevEAP",
            "  if ($rc -ne 0) { return }",
            "  $out | Where-Object { $_ -notmatch '^\\s*$' } | Select-Object -First 1",
            "}",
            "$git=Find-Exe 'git'",
            "$gv=$null",
            "if ($git) { $gv=Get-Ver $git @('--version') }",
            "if ($gv) { \"GIT|$gv\" } else { 'GIT|' }",
            "$docker=Find-Exe 'docker'",
            "if (-not $docker) {",
            "  $p=\"$env:ProgramFiles\\Docker\\Docker\\resources\\bin\\docker.exe\"",
            "  if (Test-Path -LiteralPath $p) { $docker=$p }",
            "}",
            "$dv=$null",
            "if ($docker) { $dv=Get-Ver $docker @('--version') }",
            "if ($dv) {",
            "  \"DOCKER|$dv\"",
            "  $null=@(& $docker info 2>&1)",
            "  if ($LASTEXITCODE -eq 0) { 'DAEMON|ok' } else { 'DAEMON|down' }",
            "  $cv=Get-Ver $docker @('compose','version')",
            "  if (-not $cv) {",
            "    $dc=Find-Exe 'docker-compose'",
            "    if ($dc) { $cv=Get-Ver $dc @('--version') }",
            "  }",
            "  if ($cv) { \"COMPOSE|$cv\" } else { 'COMPOSE|' }",
            "} else {",
            "  'DOCKER|'",
            "  'COMPOSE|'",
            "}",
            "$bashes=@()",
            "$bashes+=(Find-Exe 'bash')",
            "$bashes+=\"$env:ProgramFiles\\Git\\bin\\bash.exe\"",
            "$bashes+=\"${env:ProgramFiles(x86)}\\Git\\bin\\bash.exe\"",
            "$bashes+=\"$env:LOCALAPPDATA\\Programs\\Git\\bin\\bash.exe\"",
            "$bash=$null",
            "foreach ($c in $bashes) {",
            "  if ($c -and (Test-Path -LiteralPath $c)) { $bash=$c; break }",
            "}",
            "$bv=$null",
            "if ($bash) {",
            "  $t=@(& $bash -c 'echo $BASH_VERSION' 2>&1 | ForEach-Object { \"$_\" })"
                    + " | Where-Object { $_ -notmatch '^\\s*$' } | Select-Object -First 1",
            "  if ($t) { $bv=\"GNU bash, version $t\" }",
            "}",
            "if ($bv) { \"BASH|$bv\" } else { 'BASH|' }");

    private List<BaseEnvItemResp> detectRemote(Long serverId) {
        DeployServerManager.ServerWithCredential holder = serverManager.loadWithCredential(serverId);
        DeployServer server = holder.server();
        List<String> lines = new ArrayList<>();
        Session session = null;
        try {
            session = sshExecutor.openSession(server, holder.plainCredential());
            if (sshExecutor.hasPosixShell(session)) {
                sshExecutor.execute(session, REMOTE_PROBE_SCRIPT, lines::add);
            } else {
                sshExecutor.execute(session, SshExecutor.WINDOWS_POWER_SHELL_COMMAND,
                        SshExecutor.powerShellInput(WINDOWS_PROBE_SCRIPT), lines::add);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to connect to the build machine (" + server.getName() + "): "
                    + e.getMessage(), e);
        } finally {
            if (session != null) {
                session.disconnect();
            }
        }

        Map<String, String> values = new LinkedHashMap<>();
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            if (line.startsWith("[stderr]") || line.isEmpty()) {
                continue;
            }
            int cut = line.indexOf('|');
            if (cut <= 0) {
                continue;
            }
            values.putIfAbsent(line.substring(0, cut), line.substring(cut + 1).trim());
        }
        String os = mapRemoteOs(values.get("OS"));

        String gitVersion = emptyToNull(values.get("GIT"));
        String dockerVersion = emptyToNull(values.get("DOCKER"));
        String composeVersion = emptyToNull(values.get("COMPOSE"));
        String bashVersion = emptyToNull(values.get("BASH"));
        Boolean daemonOk = dockerVersion == null ? null : "ok".equalsIgnoreCase(values.get("DAEMON"));

        List<BaseEnvItemResp> result = new ArrayList<>();
        result.add(item("git", os, gitVersion != null, gitVersion, null,
                false, null, guideCommand("git", os), guideUrl("git", os)));
        result.add(item("docker", os, dockerVersion != null, dockerVersion, daemonOk,
                false, null, guideCommand("docker", os), guideUrl("docker", os)));
        result.add(item("compose", os, composeVersion != null, composeVersion, null,
                false, null, guideCommand("compose", os), guideUrl("compose", os)));
        result.add(item("gitbash", os, bashVersion != null, bashVersion, null,
                false, null, guideCommand("gitbash", os), guideUrl("gitbash", os)));
        return result;
    }

    /**
     * Maps remote uname -s (POSIX script) / OS marker (the Windows script fixes it to Windows) → unified OS id
     * (matching the front-end guide copy)
     */
    private String mapRemoteOs(String value) {
        String os = value == null ? "" : value.toLowerCase();
        if (os.contains("linux")) {
            return "linux";
        }
        if (os.contains("darwin")) {
            return "macos";
        }
        // MINGW/CYGWIN/MSYS are uname outputs under Git Bash; Windows_NT is the PowerShell script's marker when uname is unavailable
        if (os.contains("cygwin") || os.contains("msys") || os.contains("mingw") || os.contains("win")) {
            return "windows";
        }
        return "unknown";
    }

    // ==================== One-click install (platform host only, async) ====================

    /**
     * Starts a one-click install (runs asynchronously in the background; returns the running status immediately)
     */
    public BaseEnvStatusResp install(BaseEnvInstallReq req) {
        if (req.getServerId() != null) {
            throw new IllegalArgumentException("Remote install is not supported on build machines; follow the guide on the target machine");
        }
        if (req.getKey() == null || !INSTALLABLE_KEYS.contains(req.getKey())) {
            throw new IllegalArgumentException("This tool does not support online install; see the install guide");
        }
        InstallState current = installState;
        if (current != null && "running".equals(current.status())) {
            throw new IllegalStateException("A base-env install is already running; please wait");
        }
        String os = localOs();
        String command = installCommand(req.getKey(), os);
        if (command == null) {
            throw new IllegalArgumentException("No usable package manager detected (winget/apt/dnf/yum/brew); follow the install guide manually");
        }
        installState = new InstallState(req.getKey(), "running", "Installing: " + command);
        log.info("Base environment online install started: key={} command={}", req.getKey(), command);
        installExecutor.submit(() -> runInstall(req.getKey(), command));
        return statusOf(req.getKey());
    }

    /**
     * Queries install status (front-end polling)
     */
    public BaseEnvStatusResp installStatus(String key) {
        return statusOf(key);
    }

    private void runInstall(String key, String command) {
        try {
            ExecResult result = runLocal(command, INSTALL_TIMEOUT_SECONDS);
            if (result.exit() == 0) {
                installState = new InstallState(key, "success", "Install finished; re-run detection to confirm the version; "
                        + "a newly installed tool enters the current process's PATH only after the platform service restarts");
                log.info("Base environment online install finished: key={}", key);
            } else {
                installState = new InstallState(key, "failed",
                        tail(result.lines(), "install command exited with code " + result.exit()));
                log.warn("Base environment online install failed: key={} exit={}", key, result.exit());
            }
        } catch (Exception e) {
            installState = new InstallState(key, "failed", "Install failed: " + e.getMessage());
            log.warn("Base environment online install error: key={}", key, e);
        }
    }

    private BaseEnvStatusResp statusOf(String key) {
        InstallState current = installState;
        if (current == null || !current.key().equals(key)) {
            return BaseEnvStatusResp.builder().key(key).status("idle").build();
        }
        return BaseEnvStatusResp.builder()
                .key(current.key())
                .status(current.status())
                .message(current.message())
                .build();
    }

    // ==================== OS-specific guide and install commands ====================

    private String localOs() {
        if (LocalShell.isWindows()) {
            return "windows";
        }
        String name = System.getProperty("os.name", "").toLowerCase();
        return name.contains("mac") || name.contains("darwin") ? "macos" : "linux";
    }

    /**
     * One-click install command (git/gitbash only; other tools return null and fall back to the guide)
     */
    private String installCommand(String key, String os) {
        if (!INSTALLABLE_KEYS.contains(key)) {
            return null;
        }
        if ("windows".equals(os)) {
            return INSTALL_GIT_WINDOWS;
        }
        if ("macos".equals(os)) {
            return INSTALL_GIT_MACOS;
        }
        // Linux: pick by package-manager availability
        if (runLocal("command -v apt-get", 8).exit() == 0) {
            return "apt-get install -y git";
        }
        if (runLocal("command -v dnf", 8).exit() == 0) {
            return "dnf install -y git";
        }
        if (runLocal("command -v yum", 8).exit() == 0) {
            return "yum install -y git";
        }
        if (runLocal("command -v brew", 8).exit() == 0) {
            return "brew install git";
        }
        return null;
    }

    /**
     * Install guide command (copy-paste into a terminal to run manually)
     */
    private String guideCommand(String key, String os) {
        switch (key) {
            case "git", "gitbash" -> {
                return switch (os) {
                    case "windows" -> INSTALL_GIT_WINDOWS;
                    case "linux" -> "sudo apt-get install -y git   # or: sudo yum install -y git";
                    case "macos" -> INSTALL_GIT_MACOS;
                    default -> null;
                };
            }
            case "docker" -> {
                return switch (os) {
                    case "linux" -> "curl -fsSL https://get.docker.com | sh";
                    default -> null;
                };
            }
            case "compose" -> {
                return switch (os) {
                    case "linux" -> "sudo apt-get install -y docker-compose-plugin   # or: sudo yum install -y docker-compose-plugin";
                    default -> null;
                };
            }
            default -> {
                return null;
            }
        }
    }

    private String guideUrl(String key, String os) {
        switch (key) {
            case "git", "gitbash" -> {
                return "windows".equals(os) ? GUIDE_GIT_WINDOWS : GUIDE_GIT_UNIX;
            }
            case "docker" -> {
                return switch (os) {
                    case "windows" -> GUIDE_DOCKER_WINDOWS;
                    case "macos" -> GUIDE_DOCKER_MACOS;
                    case "linux" -> GUIDE_DOCKER_LINUX;
                    default -> GUIDE_COMPOSE_GENERIC;
                };
            }
            case "compose" -> {
                return "linux".equals(os) ? GUIDE_COMPOSE_LINUX : GUIDE_COMPOSE_GENERIC;
            }
            default -> {
                return null;
            }
        }
    }

    // ==================== Helpers ====================

    private BaseEnvItemResp item(String key, String os, boolean installed, String version, Boolean daemonOk,
                                 boolean installable, String installCommand, String guideCommand, String guideUrl) {
        return BaseEnvItemResp.builder()
                .key(key)
                .os(os)
                .installed(installed)
                .version(abbreviate(version))
                .daemonOk(daemonOk)
                .installable(installable)
                .installCommand(installCommand)
                .guideCommand(guideCommand)
                .guideUrl(guideUrl)
                .build();
    }

    /**
     * Runs a command locally through LocalShell's unified shell semantics (Git Bash/cmd), force-killed on timeout
     */
    private ExecResult runLocal(String command, int timeoutSeconds) {
        try {
            ProcessBuilder builder = new ProcessBuilder(LocalShell.commandOf(command));
            builder.redirectErrorStream(true);
            Map<String, String> childEnv = LocalShell.childEnvOf(command);
            if (!childEnv.isEmpty()) {
                builder.environment().putAll(childEnv);
            }
            Process process = builder.start();
            List<String> lines = new ArrayList<>();
            try (BufferedReader reader = new BufferedReader(
                    new InputStreamReader(process.getInputStream(), StandardCharsets.UTF_8))) {
                String line;
                while ((line = reader.readLine()) != null) {
                    lines.add(line);
                }
            }
            if (!process.waitFor(timeoutSeconds, TimeUnit.SECONDS)) {
                process.destroyForcibly();
                return new ExecResult(-1, lines);
            }
            return new ExecResult(process.exitValue(), lines);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new ExecResult(-1, List.of());
        } catch (Exception e) {
            return new ExecResult(-1, List.of(String.valueOf(e.getMessage())));
        }
    }

    private String firstLine(ExecResult result) {
        return result.lines().stream()
                .filter(line -> line != null && !line.isBlank())
                .findFirst()
                .map(String::trim)
                .orElse(null);
    }

    private String emptyToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    private String abbreviate(String value) {
        if (value == null || value.length() <= VERSION_MAX_LENGTH) {
            return value;
        }
        return value.substring(0, VERSION_MAX_LENGTH) + "...";
    }

    /**
     * Joins the last few output lines into a failure reason (avoids overly long output)
     */
    private String tail(List<String> lines, String fallback) {
        List<String> meaningful = lines.stream()
                .filter(line -> line != null && !line.isBlank())
                .toList();
        if (meaningful.isEmpty()) {
            return fallback;
        }
        int from = Math.max(0, meaningful.size() - 5);
        String joined = String.join(" | ", meaningful.subList(from, meaningful.size()));
        return abbreviate(joined);
    }
}
