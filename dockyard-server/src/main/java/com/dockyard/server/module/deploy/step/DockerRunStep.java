package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.toolchain.service.ToolchainManager;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalCommandRunner;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Source-build step (type=docker_run, legacy name "container build" also accepted): compiles source
 * on the build machine, dual mode
 * <ul>
 *   <li>container (default; legacy data without mode falls here): runs a one-shot container from the
 *       given image (maven/node/golang etc.), mounting the workspace into the container to run build
 *       commands — toolchains live in the image, the build machine only needs Docker</li>
 *   <li>host: runs build commands directly on the build machine, injecting the selected toolchains'
 *       env vars (JAVA_HOME/PATH prefix etc.); toolchain paths belong to the platform host, so on a
 *       remote build machine they are not injected — the machine's own system env is used</li>
 * </ul>
 * Command shape (container): docker run --rm -v {workspace}:/ws -w /ws [-e K=V ...] {image} sh -c '{cmd1 && cmd2}'
 */
@Component
public class DockerRunStep extends AbstractStepExecutor {

    /** Maven local-repo path inside the container: the host's real localRepository is always mounted here */
    private static final String CONTAINER_MAVEN_REPO = "/root/.m2/repository";

    /** settings.xml's localRepository declaration (XML comments stripped before matching, so examples never match) */
    private static final Pattern LOCAL_REPO_PATTERN =
            Pattern.compile("<localRepository>\\s*([^<]+?)\\s*</localRepository>");

    private final ToolchainManager toolchainManager;

    public DockerRunStep(CredentialCipher cipher, ToolchainManager toolchainManager) {
        super(cipher);
        this.toolchainManager = toolchainManager;
    }

    @Override
    public String type() {
        return "docker_run";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String workspace = resolvePath(config.strOrNull("workspace"), ctx, "workspace dir");
        List<String> commands = parseCommands(config, step);

        if ("host".equals(config.strOrNull("mode"))) {
            runHostBuild(config, ctx, step, sink, workspace, commands);
        } else {
            runContainerBuild(config, ctx, step, sink, workspace, commands);
        }
    }

    /**
     * Toolchain host build: injects toolchain env vars per the executing machine and ensures commands
     * run inside the workspace
     * <ul>
     *   <li>Platform host: injected as process env vars (JAVA_HOME/PATH etc.), working dir set by the
     *       executor</li>
     *   <li>Remote build machine: injected as an export prefix prepended to commands (only toolchains
     *       owned by that machine), plus an explicit cd into the workspace (the remote channel has no
     *       working-dir concept; it starts at the login user's home)</li>
     * </ul>
     */
    private void runHostBuild(StepConfig config, StepContext ctx, PipelineStepDef step,
                              TaskLogSink sink, String workspace, List<String> commands) throws Exception {
        List<Long> toolchainIds = parseToolchainIds(config, step);
        if (ctx.isRemoteBuild()) {
            String prefix = toolchainManager.remoteEnvPrefix(toolchainIds, ctx.buildServer().getId());
            if (prefix.isEmpty()) {
                sink.append(">>> Hint: the selected toolchains do not belong to build machine " + ctx.buildServer().getName()
                        + "; no env vars injected, relying on the machine's own JDK/Node installs");
            } else {
                sink.append(">>> Injected the build machine's toolchain env vars (" + prefix.trim() + ")");
            }
            sink.append(">>> Source build (build machine " + ctx.buildServer().getName() + ", workspace " + workspace + ")");
            String changeDir = changeDirPrefix(workspace, true);
            List<String> wrapped = commands.stream().map(command -> changeDir + prefix + command).toList();
            runCommands(ctx.buildRunner(), sink, wrapped, ctx.buildLocation());
            return;
        }
        Map<String, String> env = toolchainManager.buildEnv(toolchainIds);
        // The local runner supports derivation (toolchain env vars + working dir)
        LocalCommandRunner runner = ctx.localRunner() instanceof LocalCommandRunner local
                ? local.withEnv(env).withWorkDir(workspace)
                : new LocalCommandRunner(new File(workspace), env);

        sink.append(">>> Source build (platform-host toolchains, workspace " + workspace + ")");
        runCommands(runner, sink, commands, PLATFORM_LOCATION);
    }

    /**
     * Runs build commands one by one; any non-zero exit aborts (failure info includes the execution
     * location and actionable permission hints)
     */
    private void runCommands(com.dockyard.server.ssh.CommandRunner runner, TaskLogSink sink,
                             List<String> commands, String location) throws Exception {
        int total = commands.size();
        int index = 0;
        for (String command : commands) {
            index++;
            sink.append("");
            sink.append(">>> [" + index + "/" + total + "] $ " + command);
            runChecked(runner, sink, command, location);
        }
    }

    /**
     * Container build: env vars validated as KEY=VALUE whitelist before injecting into docker run -e
     */
    private void runContainerBuild(StepConfig config, StepContext ctx, PipelineStepDef step,
                                   TaskLogSink sink, String workspace, List<String> commands) throws Exception {
        String image = StepVariableResolver.resolve(config.strOrNull("image"), ctx);
        StepVariableResolver.validateImageName(image, "build image");

        List<String> envPairs = new ArrayList<>();
        for (String rawEnv : config.strList("envs")) {
            String env = StepVariableResolver.resolve(rawEnv.trim(), ctx);
            int eq = env.indexOf('=');
            if (eq <= 0 || eq == env.length() - 1) {
                throw new IllegalArgumentException("Step [" + step.getName() + "] invalid env var format (must be KEY=VALUE): " + env);
            }
            CommandValidator.checkedToken(env.substring(0, eq), "env var name");
            CommandValidator.checkedToken(env.substring(eq + 1), "env var value");
            envPairs.add(env.substring(0, eq) + "=" + LocalShell.quoteArg(env.substring(eq + 1)));
        }

        // Build commands get per-line variable substitution, joined with &&, then single-quoted for
        // the container's sh
        StringBuilder inner = new StringBuilder();
        for (String rawCommand : commands) {
            String command = StepVariableResolver.resolve(rawCommand.trim(), ctx);
            if (!inner.isEmpty()) {
                inner.append(" && ");
            }
            inner.append(command);
        }

        StringBuilder docker = new StringBuilder("docker run --rm -v ")
                .append(LocalShell.quote(workspace + ":/ws")).append(" -w /ws");
        if (ctx.isRemoteBuild()) {
            sink.append(">>> Hint: building on a remote build machine, skipping local dependency-cache mounts");
        } else {
            // Auto-mount host dependency-cache dirs (mounted only when they exist): Maven/npm/Gradle
            // rebuilds skip re-downloading deps
            appendCacheMounts(docker, sink, envPairs);
        }
        for (String envPair : envPairs) {
            docker.append(" -e ").append(envPair);
        }
        docker.append(" ").append(image).append(" sh -c ").append(LocalShell.quoteArg(inner.toString()));

        sink.append(">>> Source build (container " + image + ", workspace " + workspace + ", " + ctx.buildLocation() + ")");
        runBuild(ctx, sink, docker.toString(), null);
    }

    /**
     * Auto-mounts host dependency-cache dirs (mounted only when they exist): /root/.m2, /root/.npm,
     * /root/.gradle inside the container hold Maven/npm/Gradle caches respectively, so rebuilds skip
     * re-downloading deps
     */
    private void appendCacheMounts(StringBuilder docker, TaskLogSink sink, List<String> envPairs) {
        appendCacheMounts(docker, sink, envPairs, System.getProperty("user.home"));
    }

    void appendCacheMounts(StringBuilder docker, TaskLogSink sink, List<String> envPairs, String home) {
        String[][] caches = {
                {home + "/.npm", "/root/.npm"},
                {home + "/.gradle", "/root/.gradle"},
        };
        for (String[] cache : caches) {
            if (new File(cache[0]).isDirectory()) {
                docker.append(" -v ").append(LocalShell.quote(cache[0] + ":" + cache[1]));
                sink.append(">>> Mounted dependency cache: " + cache[0] + " -> " + cache[1]);
            }
        }
        appendMavenCache(docker, sink, envPairs, new File(home, ".m2"));
    }

    /**
     * Maven cache mount. Mounting ~/.m2 alone is not enough: settings.xml's &lt;localRepository&gt; often
     * points at a custom dir (e.g. an mvnd-specific repo), so the real cache never enters the container;
     * and Windows drive-letter paths are parsed as relative paths inside Linux containers, leaving the
     * classpath pointing at nonexistent jars and producing "package lombok does not exist" style compile
     * errors. Handling: resolve the host's real repo dir and mount it at /root/.m2/repository, and inject
     * MAVEN_OPTS=-Dmaven.repo.local to override the path declared in settings.xml (never overridden when
     * the user defined MAVEN_OPTS, only hinted)
     */
    private void appendMavenCache(StringBuilder docker, TaskLogSink sink, List<String> envPairs, File m2Dir) {
        if (!m2Dir.isDirectory()) {
            return;
        }
        docker.append(" -v ").append(LocalShell.quote(m2Dir.getPath() + ":/root/.m2"));
        sink.append(">>> Mounted dependency cache: " + m2Dir + " -> /root/.m2");

        // The default repo (~/.m2/repository) rides along with /root/.m2; only custom dirs need an extra mount
        File repo = resolveLocalRepository(m2Dir);
        File defaultRepo = new File(m2Dir, "repository");
        if (!repo.toPath().equals(defaultRepo.toPath())) {
            if (repo.isDirectory()) {
                docker.append(" -v ").append(LocalShell.quote(repo.getPath() + ":" + CONTAINER_MAVEN_REPO));
                sink.append(">>> Mounted the settings.xml custom dependency repo: " + repo + " -> " + CONTAINER_MAVEN_REPO);
            } else {
                sink.append(">>> Hint: the localRepository from settings.xml does not exist (" + repo
                        + "); the container falls back to the default repo " + CONTAINER_MAVEN_REPO);
            }
        }

        boolean userDefinedMavenOpts = envPairs.stream().anyMatch(pair -> pair.startsWith("MAVEN_OPTS="));
        if (userDefinedMavenOpts) {
            sink.append(">>> Hint: the step defines its own MAVEN_OPTS; -Dmaven.repo.local not injected, "
                    + "to hit host caches make sure settings.xml/-D args point at in-container paths yourself");
            return;
        }
        envPairs.add("MAVEN_OPTS=" + LocalShell.quoteArg("-Dmaven.repo.local=" + CONTAINER_MAVEN_REPO));
    }

    /**
     * Resolves settings.xml's &lt;localRepository&gt; (matched after comment stripping); falls back to
     * ~/.m2/repository when unset or unreadable
     */
    static File resolveLocalRepository(File m2Dir) {
        File settings = new File(m2Dir, "settings.xml");
        if (settings.isFile()) {
            try {
                String xml = Files.readString(settings.toPath(), StandardCharsets.UTF_8)
                        .replaceAll("(?s)<!--.*?-->", "");
                Matcher matcher = LOCAL_REPO_PATTERN.matcher(xml);
                if (matcher.find() && !matcher.group(1).isBlank()) {
                    return new File(matcher.group(1));
                }
            } catch (IOException e) {
                // Read failures fall back to the default repo
            }
        }
        return new File(m2Dir, "repository");
    }

    /**
     * Parses the build command list (blank lines skipped)
     */
    private List<String> parseCommands(StepConfig config, PipelineStepDef step) {
        List<String> commands = new ArrayList<>();
        for (String raw : config.strList("command")) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            commands.add(raw.trim());
        }
        if (commands.isEmpty()) {
            throw new IllegalArgumentException("Step [" + step.getName() + "] has no build commands configured");
        }
        return commands;
    }

    /**
     * Parses the toolchain ID list (required in host mode, elements accept numbers/strings)
     */
    private List<Long> parseToolchainIds(StepConfig config, PipelineStepDef step) {
        List<Long> ids = new ArrayList<>();
        if (config.map().get("toolchainIds") instanceof List<?> rawIds) {
            for (Object raw : rawIds) {
                try {
                    ids.add(Long.valueOf(String.valueOf(raw)));
                } catch (NumberFormatException e) {
                    throw new IllegalArgumentException("Step [" + step.getName() + "] invalid toolchain ID: " + raw);
                }
            }
        }
        if (ids.isEmpty()) {
            throw new IllegalArgumentException("Step [" + step.getName() + "] host toolchain mode requires at least one toolchain");
        }
        return ids;
    }
}
