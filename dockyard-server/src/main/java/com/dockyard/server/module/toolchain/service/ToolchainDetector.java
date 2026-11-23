package com.dockyard.server.module.toolchain.service;

import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.module.toolchain.repository.DeployToolchainRepository;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployToolchain;
import com.dockyard.server.domain.dto.resp.ToolchainDetectResp;
import com.jcraft.jsch.Session;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Toolchain auto-detection: discovers JDK/Maven/Node/Gradle install dirs on the platform host or a
 * given build machine
 * <ul>
 *   <li>Platform host: env vars → PATH → common install dirs; each candidate is validated with
 *       {@code {home}/bin/{binary}} and probed for its version</li>
 *   <li>Build machine: one SSH session collects every candidate, branching on the remote shell type
 *       (Linux/macOS run the POSIX script, Windows runs the PowerShell script); the three-level
 *       lookup (env vars → PATH → common dirs) matches the local detection</li>
 * </ul>
 * Candidates are deduplicated by install dir and flagged with whether each path is already managed,
 * so the front end can tick and batch-manage entries
 */
@Slf4j
@Component
public class ToolchainDetector {

    /** Max candidates returned per type (an over-common dir would otherwise slow probing down) */
    private static final int MAX_PER_TYPE = 12;

    /** Type -> name-matching rules under common install dirs */
    private static final Map<String, Pattern> NAME_PATTERNS = Map.of(
            "jdk", Pattern.compile("(?i).*(jdk|jre|java|temurin|corretto|zulu|semeru|liberica|graal).*"),
            "maven", Pattern.compile("(?i)^(apache-)?maven.*"),
            "node", Pattern.compile("(?i)^node(js)?.*"),
            "gradle", Pattern.compile("(?i)^gradle.*"));

    /** Type -> env var names (by priority) */
    private static final Map<String, List<String>> ENV_NAMES = Map.of(
            "jdk", List.of("JAVA_HOME"),
            "maven", List.of("M2_HOME", "MAVEN_HOME"),
            "node", List.of("NODE_HOME", "NVM_BIN"),
            "gradle", List.of("GRADLE_HOME"));

    /**
     * Build-machine lookup script (POSIX shell): one SSH session outputs every candidate
     * <p>
     * Output protocol: {@code F|type|dir} marks a discovered candidate; {@code V|type|dir|version-line}
     * is that candidate's first version output line; output from non-Linux/macOS systems is turned
     * into a hint by the server
     * <p>
     * SSH exec runs a non-login, non-interactive shell (equivalent to bash -c): /etc/profile and
     * ~/.bashrc are not loaded, leaving JAVA_HOME empty and PATH minimal — the root cause of "works
     * in the operator's terminal but invisible to detection". Simply sourcing profiles back is not
     * an option: many operators put JAVA_HOME/PATH behind ~/.bashrc's "return when non-interactive"
     * guard (Ubuntu's default), and sourcing stops right there. So the environment is captured in
     * sub-shells in the order interactive login shell → interactive shell → plain shell (the
     * sub-shell isolates return/exit/set -eu/set -f inside the profiles without breaking the outer
     * scan); the marker lines are handed back and exported in the outer shell, then command -v maps
     * binaries from PATH back to their install root (readlink resolves symlinks, alternatives
     * included), and common dirs plus first-level subdirs serve as the final fallback — matching the
     * "env vars → PATH → common dirs" capability of the local localCandidates detection
     */
    private static final String REMOTE_SCAN_SCRIPT = String.join("\n",
            "OS=$(uname -s 2>/dev/null)",
            "case \"$OS\" in",
            "  Linux|Darwin) ;;",
            "  *) echo \"UNSUPPORTED|$OS\"; exit 0 ;;",
            "esac",
            // If the remote default shell is itself a login shell (profiles already loaded), defuse its
            // set -u/set -f so they cannot break this script
            "set +f +u +e 2>/dev/null",
            // The sub-shell loads login/interactive configs and emits only two marker lines (noise outside
            // stdout does not affect marker-line parsing);
            // emitted via the EXIT trap: some operators put an exit at the end of bashrc — the shell dies
            // there, yet the trap still carries out the accumulated env
            "ENV_DUMP='__env_dump(){ printf \"@@JH=%s@@\\n@@PA=%s@@\\n\" \"${JAVA_HOME:-}\" \"${PATH:-}\"; }; trap \"__env_dump\" EXIT; for f in /etc/profile \"$HOME/.bash_profile\" \"$HOME/.bashrc\" \"$HOME/.profile\" \"$HOME/.zprofile\"; do [ -f \"$f\" ] && . \"$f\" >/dev/null 2>&1; done'",
            "__env=$(bash -l -i -c \"$ENV_DUMP\" </dev/null 2>/dev/null)",
            "[ -n \"$__env\" ] || __env=$(bash -i -c \"$ENV_DUMP\" </dev/null 2>/dev/null)",
            "[ -n \"$__env\" ] || __env=$(bash -c \"$ENV_DUMP\" </dev/null 2>/dev/null)",
            "[ -n \"$__env\" ] || __env=$(sh -c \"$ENV_DUMP\" </dev/null 2>/dev/null)",
            "__jh=$(printf '%s\\n' \"$__env\" | sed -n 's/^@@JH=\\(.*\\)@@$/\\1/p' | head -n 1)",
            "__pa=$(printf '%s\\n' \"$__env\" | sed -n 's/^@@PA=\\(.*\\)@@$/\\1/p' | head -n 1)",
            // JAVA_HOME injected by a registered JDK toolchain (envPrefix) wins and must not be
            // overwritten by the sub-shell result
            "[ -n \"$JAVA_HOME\" ] || [ -z \"$__jh\" ] || JAVA_HOME=\"$__jh\"",
            // The recovered PATH goes first: it is the set that actually works in the operator's terminal
            // (the same-name /usr/bin symlink from the minimal PATH must not win)
            "[ -z \"$__pa\" ] || PATH=\"$__pa:$PATH\"",
            "export JAVA_HOME PATH",
            "binhome() {",
            "  p=$(command -v \"$1\" 2>/dev/null) || return 0",
            "  r=$(readlink -f \"$p\" 2>/dev/null)",
            "  [ -n \"$r\" ] || r=$p",
            "  d=$(dirname \"$r\")",
            "  [ \"$(basename \"$d\")\" = bin ] && dirname \"$d\"",
            "}",
            "probe() {",
            "  t=$1; b=$2; arg=$3; shift 3",
            "  for d in \"$@\"; do",
            "    [ -n \"$d\" ] && [ -x \"$d/bin/$b\" ] || continue",
            "    echo \"F|$t|$d\"",
            "    out=$(\"$d/bin/$b\" $arg 2>&1)",
            "    rc=$?",
            "    # Probe failures (e.g. Maven missing JAVA_HOME) do not backfill the version: error text must never be shown as a version",
            "    [ $rc -ne 0 ] && continue",
            "    line=$(printf '%s\\n' \"$out\" | grep -v '^[[:space:]]*$' | head -n 1)",
            "    [ -n \"$line\" ] && echo \"V|$t|$d|$line\"",
            "  done",
            "}",
            // /opt/* and /usr/local/* are not filtered by name: any dir whose bin holds the binary is a
            // candidate, supporting custom directory layouts
            "probe jdk java -version \"$JAVA_HOME\" \"$(binhome java)\" /usr/lib/jvm/* /usr/java/* /opt/* /opt/*jdk* /opt/*java*"
                    + " /usr/local/* /usr/local/*jdk* /usr/local/*java* \"$HOME\"/* \"$HOME/.sdkman/candidates/java\"/* \"$HOME/.jdks\"/*",
            "probe maven mvn -version \"$M2_HOME\" \"$MAVEN_HOME\" \"$(binhome mvn)\" /opt/* /opt/*maven* /opt/*Maven*"
                    + " /usr/local/* /usr/local/*maven* /usr/share/maven* \"$HOME\"/* \"$HOME/.sdkman/candidates/maven\"/*",
            "probe node node --version \"$NODE_HOME\" \"$(binhome node)\" /usr/local/lib/nodejs/* /opt/*node* /usr/local/*node*"
                    + " /usr/local/* /opt/* \"$HOME/.nvm/versions/node\"/*",
            "probe gradle gradle --version \"$GRADLE_HOME\" \"$(binhome gradle)\" /opt/* /opt/*gradle* /usr/local/*gradle*"
                    + " /usr/local/* \"$HOME/.sdkman/candidates/gradle\"/*");

    /**
     * Windows build-machine lookup script (PowerShell, same F|/V| protocol as the POSIX script):
     * the Windows OpenSSH default shell is cmd/PowerShell, where even uname cannot run, so the POSIX
     * script is unusable and Windows build machines had no working auto-detection before. The
     * three-level lookup matches the local detection: registry env vars (the true source of Windows
     * env vars, immune to stale values inherited when sshd/the service process started)
     * → PATH mapping binaries back to install roots → common install dirs. The script is delivered
     * via stdin (see {@link SshExecutor#powerShellInput}); its body stays pure ASCII to avoid
     * decoding ambiguity
     */
    private static final String WINDOWS_SCAN_SCRIPT = String.join("\n",
            "$ErrorActionPreference='SilentlyContinue'",
            // With redirected output (no console) powershell.exe writes in the local OEM code page while
            // Java reads UTF-8, so non-ASCII install dir names turn to mojibake; force UTF-8
            // (failures ignored when no console handle exists)
            "try { [Console]::OutputEncoding=[System.Text.Encoding]::UTF8 } catch {}",
            "function Get-RegEnv([string]$n) {",
            "  $v=[Environment]::GetEnvironmentVariable($n,'Machine')",
            "  if (-not $v) { $v=[Environment]::GetEnvironmentVariable($n,'User') }",
            "  $v",
            "}",
            "$mp=[Environment]::GetEnvironmentVariable('PATH','Machine')",
            "$up=[Environment]::GetEnvironmentVariable('PATH','User')",
            "if ($mp -or $up) { $env:PATH = (@($mp,$up,$env:PATH) | Where-Object { $_ }) -join ';' }",
            "foreach ($n in 'JAVA_HOME','M2_HOME','MAVEN_HOME','GRADLE_HOME','NODE_HOME') {",
            "  $v=Get-RegEnv $n",
            "  if ($v -and -not [Environment]::GetEnvironmentVariable($n)) { [Environment]::SetEnvironmentVariable($n,$v,'Process') }",
            "}",
            "$script:cnt=@{}",
            "function Send-Found([string]$t,[string]$h,[string]$b,[string]$a) {",
            "  if (-not $h) { return }",
            "  $h=$h.Trim().TrimEnd('\\')",
            "  if (-not $h) { return }",
            "  if (-not $script:cnt[$t]) { $script:cnt[$t]=0 }",
            "  $script:cnt[$t]++",
            "  if ($script:cnt[$t] -gt 12) { return }",
            "  $exe=$null",
            "  foreach ($p in \"$h\\bin\\$b.exe\",\"$h\\bin\\$b.cmd\",\"$h\\bin\\$b.bat\",\"$h\\$b.exe\") {",
            "    if (Test-Path -LiteralPath $p -PathType Leaf) { $exe=$p; break }",
            "  }",
            "  if (-not $exe) { return }",
            "  \"F|$t|$h\"",
            // Version lines often go to stderr (java -version etc.): with EAP=SilentlyContinue the error
            // records merged in via 2>&1 are discarded outright, so probe with Continue temporarily restored
            // to capture the text; grab the exit code immediately too (before later statements rewrite it)
            "  $prevEAP=$ErrorActionPreference; $ErrorActionPreference='Continue'",
            "  $out=@(& $exe $a 2>&1 | ForEach-Object { \"$_\" })",
            "  $rc=$LASTEXITCODE",
            "  $ErrorActionPreference=$prevEAP",
            "  # Probe failures (e.g. Maven missing JAVA_HOME) do not backfill the version: error text must never be shown as a version",
            "  if ($rc -ne 0) { return }",
            "  $line=$out | Where-Object { $_ -notmatch '^\\s*$' } | Select-Object -First 1",
            "  if ($line) { \"V|$t|$h|$line\" }",
            "}",
            "Send-Found 'jdk' (Get-RegEnv 'JAVA_HOME') 'java' '-version'",
            "Send-Found 'maven' (Get-RegEnv 'M2_HOME') 'mvn' '-version'",
            "Send-Found 'maven' (Get-RegEnv 'MAVEN_HOME') 'mvn' '-version'",
            "Send-Found 'gradle' (Get-RegEnv 'GRADLE_HOME') 'gradle' '--version'",
            "Send-Found 'node' (Get-RegEnv 'NODE_HOME') 'node' '--version'",
            "$specs=@()",
            "$specs+=,@('jdk','java','-version')",
            "$specs+=,@('maven','mvn','-version')",
            "$specs+=,@('node','node','--version')",
            "$specs+=,@('gradle','gradle','--version')",
            "foreach ($s in $specs) {",
            "  $c=Get-Command $s[1] -CommandType Application -ErrorAction SilentlyContinue | Select-Object -First 1",
            "  if ($c -and $c.Source -and $c.Source -notmatch '(?i)windowsapps|syshandlersvc') {",
            "    $d=Split-Path $c.Source -Parent",
            "    if ((Split-Path $d -Leaf) -ieq 'bin') { $d=Split-Path $d -Parent }",
            "    Send-Found $s[0] $d $s[1] $s[2]",
            "  }",
            "}",
            "$pf=$env:ProgramFiles",
            "$ld=$env:LOCALAPPDATA",
            "$pd=$env:ProgramData",
            "$ud=$env:USERPROFILE",
            "foreach ($r in \"$pf\\Java\",\"$pf\\Eclipse Adoptium\",\"$pf\\Microsoft\",\"$pf\\Amazon Corretto\",\"$pf\\Zulu\",\"$pf\\BellSoft\",\"$pf\\Semeru\",\"$pf\\IBM\",\"${env:ProgramFiles(x86)}\\Java\",\"$ud\\.jdks\") {",
            "  if (Test-Path -LiteralPath $r) {",
            "    Get-ChildItem -LiteralPath $r -Directory | Where-Object { $_.Name -match '(?i)(jdk|jre|java|temurin|corretto|zulu|semeru|liberica|graal)' } | ForEach-Object { Send-Found 'jdk' $_.FullName 'java' '-version' }",
            "  }",
            "}",
            "foreach ($r in \"$pf\\Apache\",\"$pf\",\"$pd\\chocolatey\\lib\",\"$ud\\scoop\\apps\") {",
            "  if (Test-Path -LiteralPath $r) {",
            "    Get-ChildItem -LiteralPath $r -Directory | Where-Object { $_.Name -match '^(apache-)?maven' } | ForEach-Object { Send-Found 'maven' $_.FullName 'mvn' '-version' }",
            "  }",
            "}",
            "Send-Found 'node' \"$pf\\nodejs\" 'node' '--version'",
            "foreach ($r in \"$ld\\Programs\",\"$ud\\scoop\\apps\") {",
            "  if (Test-Path -LiteralPath $r) {",
            "    Get-ChildItem -LiteralPath $r -Directory | Where-Object { $_.Name -match '(?i)^node' } | ForEach-Object { Send-Found 'node' $_.FullName 'node' '--version' }",
            "  }",
            "}",
            "foreach ($r in \"$pf\\Gradle\",\"$pf\",\"$pd\\chocolatey\\lib\",\"$ud\\scoop\\apps\") {",
            "  if (Test-Path -LiteralPath $r) {",
            "    Get-ChildItem -LiteralPath $r -Directory | Where-Object { $_.Name -match '^gradle' } | ForEach-Object { Send-Found 'gradle' $_.FullName 'gradle' '--version' }",
            "  }",
            "}");

    @Autowired
    private DeployToolchainRepository toolchainRepository;

    @Autowired
    private DeployServerManager serverManager;

    @Autowired
    private SshExecutor sshExecutor;

    /**
     * Detects toolchain install dirs
     *
     * @param type     type; empty means all types
     * @param serverId target server ID (the is_local=1 platform-host record probes locally, others
     *                 probe the build machine over SSH)
     */
    public List<ToolchainDetectResp> detect(String type, Long serverId) {
        return detect(type, serverId, Map.of(), null);
    }

    /**
     * Detects toolchain install dirs (platform-host detection carries extra env vars; the build-machine
     * SSH script gets env vars prefixed)
     */
    public List<ToolchainDetectResp> detect(String type, Long serverId, Map<String, String> localExtraEnv,
                                            String remoteEnvPrefix) {
        List<String> types = resolveTypes(type);
        boolean local = serverId == null || serverManager.isLocal(serverId);
        List<Found> found = local
                ? detectLocal(types, localExtraEnv)
                : detectRemote(serverId, types, remoteEnvPrefix);
        Map<String, DeployToolchain> registered = registeredIndex(serverId);

        List<ToolchainDetectResp> result = new ArrayList<>();
        Set<String> emitted = new LinkedHashSet<>();
        for (Found item : found) {
            String key = keyOf(item.type(), item.homePath());
            if (!emitted.add(key)) {
                continue;
            }
            DeployToolchain exists = registered.get(key);
            result.add(ToolchainDetectResp.builder()
                    .type(item.type())
                    .homePath(item.homePath())
                    .version(item.version())
                    .source(item.source())
                    .sourceDetail(item.detail())
                    .registered(exists != null)
                    .toolchainId(exists == null ? null : exists.getId())
                    .build());
        }
        log.info("Toolchain auto-detection: machine={} types={} found {}", local ? "platform host" : "#" + serverId,
                types, result.size());
        return result;
    }

    /**
     * Platform-host detection
     */
    private List<Found> detectLocal(List<String> types, Map<String, String> extraEnv) {
        List<Found> result = new ArrayList<>();
        for (String type : types) {
            int count = 0;
            for (Candidate candidate : localCandidates(type)) {
                if (count >= MAX_PER_TYPE) {
                    break;
                }
                String home = LocalShell.normalizeHomePath(candidate.home());
                if (!ToolchainProbe.existsLocally(type, home)) {
                    continue;
                }
                result.add(new Found(type, home, ToolchainProbe.probeLocalQuietly(type, home, extraEnv),
                        candidate.source(), candidate.detail()));
                count++;
            }
        }
        return result;
    }

    /**
     * Local candidate sources: env vars → PATH → common install dirs → fixed roots
     */
    private List<Candidate> localCandidates(String type) {
        List<Candidate> list = new ArrayList<>();
        for (String envName : ENV_NAMES.getOrDefault(type, List.of())) {
            String value = trimToNull(System.getenv(envName));
            if (value == null) {
                // Windows: service/platform-process env vars are inherited at startup, so JAVA_HOME set
                // later via the GUI is invisible in-process → fall back to the registry (null on
                // non-Windows, behavior unchanged)
                value = trimToNull(LocalShell.registryEnv(envName));
            }
            if (value != null) {
                list.add(new Candidate(stripQuotes(value), "env", envName));
            }
        }
        String path = System.getenv("PATH");
        if (LocalShell.isWindows()) {
            String regPath = LocalShell.registryPath();
            if (regPath != null) {
                path = path == null ? regPath : path + File.pathSeparator + regPath;
            }
        }
        if (path != null) {
            for (String dir : path.split(File.pathSeparator)) {
                String home = homeOfBinDir(dir);
                if (home != null) {
                    list.add(new Candidate(home, "path", dir));
                }
            }
        }
        Pattern pattern = NAME_PATTERNS.get(type);
        if (pattern != null) {
            for (String root : scanRoots(type)) {
                scanChildren(root, pattern, type, list);
            }
        }
        for (String root : fixedRoots(type)) {
            list.add(new Candidate(root, "scan", root));
        }
        return list;
    }

    /**
     * Parent dirs of common install locations (their direct children are scanned and filtered by the
     * name rules)
     */
    private List<String> scanRoots(String type) {
        List<String> roots = new ArrayList<>();
        if (LocalShell.isWindows()) {
            String programFiles = System.getenv("ProgramFiles");
            String programFilesX86 = System.getenv("ProgramFiles(x86)");
            String userHome = System.getProperty("user.home");
            String localAppData = System.getenv("LOCALAPPDATA");
            switch (type) {
                case "jdk" -> {
                    addPath(roots, programFiles, "Java");
                    addPath(roots, programFiles, "Eclipse Adoptium");
                    addPath(roots, programFiles, "Microsoft");
                    addPath(roots, programFiles, "Amazon Corretto");
                    addPath(roots, programFiles, "Zulu");
                    addPath(roots, programFiles, "BellSoft");
                    addPath(roots, programFiles, "Semeru");
                    addPath(roots, programFiles, "IBM");
                    addPath(roots, programFiles, null);
                    addPath(roots, programFilesX86, "Java");
                    addPath(roots, userHome, ".jdks");
                }
                case "maven" -> {
                    addPath(roots, programFiles, "Apache");
                    addPath(roots, programFiles, null);
                    addPath(roots, System.getenv("ProgramData"), "chocolatey\\lib");
                    addPath(roots, userHome, "scoop\\apps");
                }
                case "node" -> {
                    addPath(roots, programFiles, null);
                    addPath(roots, localAppData, "Programs");
                    addPath(roots, userHome, "scoop\\apps");
                }
                case "gradle" -> {
                    addPath(roots, programFiles, "Gradle");
                    addPath(roots, programFiles, null);
                }
                default -> { }
            }
        } else {
            String userHome = System.getProperty("user.home");
            switch (type) {
                case "jdk" -> {
                    roots.add("/usr/lib/jvm");
                    roots.add("/usr/java");
                    roots.add("/opt");
                    roots.add("/usr/local");
                    roots.add(userHome + "/.sdkman/candidates/java");
                    roots.add(userHome + "/.jdks");
                }
                case "maven" -> {
                    roots.add("/opt");
                    roots.add("/usr/local");
                    roots.add("/usr/share");
                    roots.add(userHome + "/.sdkman/candidates/maven");
                }
                case "node" -> {
                    roots.add("/opt");
                    roots.add("/usr/local/lib/nodejs");
                    roots.add("/usr/local");
                    roots.add(userHome + "/.nvm/versions/node");
                }
                case "gradle" -> {
                    roots.add("/opt");
                    roots.add("/usr/local");
                    roots.add(userHome + "/.sdkman/candidates/gradle");
                }
                default -> { }
            }
        }
        return roots;
    }

    /**
     * Roots worth trying no matter where the tool is installed (an executable under {root}/bin)
     */
    private List<String> fixedRoots(String type) {
        if (LocalShell.isWindows()) {
            return List.of();
        }
        // Distro-bundled versions on Linux: /usr/bin/node maps to the root dir /usr
        return "node".equals(type) ? List.of("/usr", "/usr/local") : List.of("/usr");
    }

    /**
     * Scans the direct children of a dir; a child whose name matches the type rule becomes a candidate
     */
    private void scanChildren(String root, Pattern pattern, String type, List<Candidate> out) {
        File dir = new File(root);
        if (!dir.isDirectory()) {
            return;
        }
        File[] children = dir.listFiles();
        if (children == null) {
            return;
        }
        List<File> sorted = new ArrayList<>(Arrays.asList(children));
        sorted.sort(Comparator.comparing(File::getName, String.CASE_INSENSITIVE_ORDER));
        for (File child : sorted) {
            if (child.isDirectory() && pattern.matcher(child.getName()).matches()) {
                out.add(new Candidate(child.getPath(), "scan", root));
            }
        }
    }

    /**
     * Build-machine detection (two steps in one session: identify the remote shell type first, then run
     * the matching scan script; when envPrefix is non-null, env vars are prefixed — e.g. the registered
     * JDK toolchain's export JAVA_HOME for that machine — so Maven/Gradle candidates can be probed)
     * <p>
     * POSIX shells (WSL included) run REMOTE_SCAN_SCRIPT; everything else (cmd/PowerShell default
     * shells, or Git Bash's MINGW/CYGWIN) is a Windows build machine running the PowerShell script —
     * Windows build-machine auto-detection used to be entirely unavailable (the POSIX script could not
     * run even one line)
     */
    private List<Found> detectRemote(Long serverId, List<String> types, String envPrefix) {
        DeployServerManager.ServerWithCredential holder = serverManager.loadWithCredential(serverId);
        DeployServer server = holder.server();
        List<String> lines = new ArrayList<>();
        Session session = null;
        try {
            session = sshExecutor.openSession(server, holder.plainCredential());
            if (sshExecutor.hasPosixShell(session)) {
                sshExecutor.execute(session,
                        envPrefix == null ? REMOTE_SCAN_SCRIPT : envPrefix + REMOTE_SCAN_SCRIPT, lines::add);
            } else {
                sshExecutor.execute(session, SshExecutor.WINDOWS_POWER_SHELL_COMMAND,
                        SshExecutor.powerShellInput(WINDOWS_SCAN_SCRIPT), lines::add);
            }
        } catch (Exception e) {
            throw new IllegalStateException("Failed to connect to the build machine (" + server.getName() + "): " + e.getMessage(), e);
        } finally {
            if (session != null) {
                session.disconnect();
            }
        }

        Map<String, Found> candidates = new LinkedHashMap<>();
        Map<String, String> versions = new LinkedHashMap<>();
        for (String raw : lines) {
            String line = raw == null ? "" : raw.trim();
            // The output stream may start with a UTF-8 BOM (a legacy of console encoding switching);
            // the first protocol line must not be lost to it
            if (line.startsWith("\uFEFF")) {
                line = line.substring(1).trim();
            }
            if (line.startsWith("UNSUPPORTED|")) {
                throw new IllegalStateException("The OS [" + line.substring("UNSUPPORTED|".length())
                        + "] of build machine " + server.getName()
                        + " is not supported for auto-detection; enter the install dir manually");
            }
            if (line.startsWith("F|")) {
                String[] parts = line.split("\\|", 3);
                if (parts.length == 3) {
                    candidates.putIfAbsent(parts[1] + "|" + normalize(parts[2]),
                            new Found(parts[1], parts[2], null, "scan", server.getName()));
                }
            } else if (line.startsWith("V|")) {
                String[] parts = line.split("\\|", 4);
                if (parts.length == 4) {
                    versions.putIfAbsent(parts[1] + "|" + normalize(parts[2]), parts[3].trim());
                }
            }
        }
        if (candidates.isEmpty()) {
            // On zero hits, log the script's raw output: otherwise reports like "works in the terminal but
            // detection comes up empty" cannot be diagnosed server-side
            log.warn("Toolchain scan on the build machine found no candidates: machine={} types={}, script output {} lines: {}", server.getName(), types,
                    lines.size(), lines.stream().limit(50).collect(Collectors.joining(" | ")));
        }

        List<Found> result = new ArrayList<>();
        for (Map.Entry<String, Found> entry : candidates.entrySet()) {
            Found found = entry.getValue();
            if (!types.contains(found.type())) {
                continue;
            }
            String version = versions.get(entry.getKey());
            result.add(new Found(found.type(), found.homePath(), version, found.source(), found.detail()));
        }
        return result;
    }

    /**
     * Index of already-managed toolchains: key is type|normalized path
     */
    private Map<String, DeployToolchain> registeredIndex(Long serverId) {
        Map<String, DeployToolchain> index = new LinkedHashMap<>();
        for (DeployToolchain toolchain : toolchainRepository.findByServer(serverId)) {
            index.putIfAbsent(keyOf(toolchain.getType(), toolchain.getHomePath()), toolchain);
        }
        return index;
    }

    private List<String> resolveTypes(String type) {
        if (!StringUtils.hasText(type)) {
            return ToolchainProbe.supportedTypes();
        }
        String value = type.trim();
        if (!ToolchainProbe.isSupportedType(value)) {
            throw new IllegalArgumentException("Unsupported toolchain type: " + type);
        }
        return List.of(value);
    }

    private String keyOf(String type, String homePath) {
        return (type == null ? "" : type) + "|" + normalize(homePath);
    }

    /** Path normalization: unified separators, trailing slashes trimmed, lower-cased; used to compare installs */
    static String normalize(String homePath) {
        if (homePath == null) {
            return "";
        }
        String value = homePath.trim().replace('\\', '/');
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.toLowerCase(Locale.ROOT);
    }

    /**
     * Maps a PATH entry back to its install root: {root}/bin → {root}, others as-is
     */
    private String homeOfBinDir(String dir) {
        String value = trimToNull(dir);
        if (value == null) {
            return null;
        }
        value = stripQuotes(value).replaceAll("[\\\\/]+$", "");
        if (value.isEmpty()) {
            return LocalShell.isWindows() ? null : "/";
        }
        int cut = Math.max(value.lastIndexOf('\\'), value.lastIndexOf('/'));
        String last = cut < 0 ? value : value.substring(cut + 1);
        if (!"bin".equalsIgnoreCase(last)) {
            return value;
        }
        String parent = cut <= 0 ? value.substring(0, Math.max(cut, 0)) : value.substring(0, cut);
        if (parent.isEmpty() || parent.endsWith(":")) {
            return value;
        }
        return parent;
    }

    private void addPath(List<String> roots, String base, String child) {
        String value = trimToNull(base);
        if (value == null) {
            return;
        }
        roots.add(child == null ? value : value + File.separator + child);
    }

    private String stripQuotes(String value) {
        String result = value.trim();
        if (result.length() >= 2 && result.startsWith("\"") && result.endsWith("\"")) {
            result = result.substring(1, result.length() - 1);
        }
        return result.trim();
    }

    private String trimToNull(String value) {
        if (value == null) {
            return null;
        }
        String trimmed = value.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    /**
     * Candidate install dir
     */
    private record Candidate(String home, String source, String detail) {
    }

    /**
     * Detection hit
     */
    private record Found(String type, String homePath, String version, String source, String detail) {
    }
}
