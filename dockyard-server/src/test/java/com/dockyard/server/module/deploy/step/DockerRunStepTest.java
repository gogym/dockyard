package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.module.toolchain.service.ToolchainManager;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.RecordingCommandRunner;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * docker_run containerized-build step tests: command assembly / single-quote escaping / env vars / validation
 */
class DockerRunStepTest {

    /** Platform-host command channel */
    private RecordingCommandRunner localRunner;
    /** Build-machine command channel (used when the service configures a build machine) */
    private RecordingCommandRunner buildRunner;
    private ToolchainManager toolchainManager;
    private DockerRunStep step;
    private TaskLogSink sink;

    @BeforeEach
    void setUp() {
        localRunner = new RecordingCommandRunner();
        buildRunner = new RecordingCommandRunner();
        toolchainManager = mock(ToolchainManager.class);
        step = new DockerRunStep(mock(CredentialCipher.class), toolchainManager);
        sink = new TaskLogSink(1L, mock(DeployTaskLogRepository.class), mock(LogStreamService.class));
    }

    private StepContext buildContext() {
        return buildContext(null);
    }

    /**
     * Build context: a non-null buildServer simulates "a build machine configured"; build-side steps must
     * go through buildRunner
     */
    private StepContext buildContext(DeployServer buildServer) {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("test-server");
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setDeployTag("v1.2.0");
        return new StepContext(localRunner, mock(SshCommandRunner.class), server, service, task,
                "v1.2.0", "test", buildServer == null ? localRunner : buildRunner, buildServer);
    }

    private DeployServer buildServer() {
        DeployServer builder = new DeployServer();
        builder.setId(2L);
        builder.setName("builder-1");
        builder.setHost("10.0.0.9");
        builder.setSshPort(22);
        builder.setSshUser("build");
        builder.setStatus(1);
        return builder;
    }

    private PipelineStepDef buildStep(Map<String, Object> config) {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("docker_run");
        def.setName("Maven build");
        def.setConfig(config);
        return def;
    }

    private String executeAndCapture(Map<String, Object> config) throws Exception {
        step.execute(buildContext(), buildStep(config), sink);
        return localRunner.last();
    }

    @Test
    void basicCommandShouldMountWorkspaceAndRunImage() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "maven:3.9-eclipse-temurin-17");
        config.put("workspace", "/home/deploy/workspace/gateway");
        config.put("command", List.of("mvn clean package -DskipTests"));

        String command = executeAndCapture(config);

        // Host dependency-cache mounts may be present; assert only the head/tail shape (the trailing sh -c quoting varies with shell semantics)
        assertTrue(command.startsWith("docker run --rm -v '/home/deploy/workspace/gateway:/ws' -w /ws"), command);
        assertTrue(command.endsWith("maven:3.9-eclipse-temurin-17 sh -c "
                + LocalShell.quoteArg("mvn clean package -DskipTests")), command);
    }

    @Test
    void remoteBuildShouldRunOnBuildRunnerWithoutCacheMounts() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "maven:3.9-eclipse-temurin-17");
        config.put("workspace", "/data/build/gateway");
        config.put("command", List.of("mvn clean package -DskipTests"));

        step.execute(buildContext(buildServer()), buildStep(config), sink);

        // Build commands run on the build machine only, never locally
        assertTrue(localRunner.isEmpty());
        String command = buildRunner.last();
        assertTrue(command.startsWith("docker run --rm -v '/data/build/gateway:/ws' -w /ws"), command);
        assertTrue(command.endsWith("sh -c " + LocalShell.quoteArg("mvn clean package -DskipTests")), command);
        // Local cache dirs (~/.m2 etc.) are meaningless on the build machine and must not appear in the command
        assertFalse(command.matches(".* -v .*\\.m2:.*"), command);
    }

    /**
     * Remote host-mode build: the SSH execution channel starts in the login user's home; without an explicit
     * cd into the workspace, mvn reports "Could not find the selected project in the reactor" from the home
     * dir, hiding the real cause
     */
    @Test
    void hostBuildOnRemoteMachineShouldEnterWorkspaceFirst() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("mode", "host");
        config.put("workspace", "/home/ubuntu/dockyard");
        config.put("toolchainIds", List.of(1));
        config.put("command", List.of("mvn -B -pl dockyard-server -am clean package -DskipTests"));
        when(toolchainManager.remoteEnvPrefix(anyList(), anyLong()))
                .thenReturn("export JAVA_HOME='/home/jdk-21'; export PATH='/home/jdk-21'/bin:\"$PATH\"; ");

        step.execute(buildContext(buildServer()), buildStep(config), sink);

        String command = buildRunner.last();
        assertTrue(command.startsWith("cd '/home/ubuntu/dockyard' || { echo"), command);
        // The toolchain export prefix ends with a semicolon, so && guards only the first export; a failed cd must terminate the session outright
        assertTrue(command.contains("; exit 1; }; export JAVA_HOME='/home/jdk-21'"), command);
        assertTrue(command.endsWith("mvn -B -pl dockyard-server -am clean package -DskipTests"), command);
        assertTrue(localRunner.isEmpty());
    }

    @Test
    void changeDirPrefixShouldFollowTargetShellSemantics() {
        String posix = AbstractStepExecutor.changeDirPrefix("/data/build/gateway", true);
        assertTrue(posix.startsWith("cd '/data/build/gateway' || { echo "), posix);
        assertTrue(posix.endsWith("; exit 1; }; "), posix);

        // A remote drive-letter path takes cmd syntax (/d is mandatory across drives); on the platform host with Git Bash it stays bash syntax
        assertEquals("cd /d \"D:\\build\\ws\" && ", AbstractStepExecutor.changeDirPrefix("D:/build/ws", true));
        if (LocalShell.isCmdMode()) {
            assertTrue(AbstractStepExecutor.changeDirPrefix("D:/build/ws", false)
                    .startsWith("cd /d \"D:\\build\\ws\" && "));
        } else {
            assertTrue(AbstractStepExecutor.changeDirPrefix("D:/build/ws", false)
                    .startsWith("cd 'D:/build/ws' || { echo "));
        }
    }

    @Test
    void multipleCommandsShouldJoinWithDoubleAnd() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "/home/deploy/ws/web");
        config.put("command", List.of("npm install", "npm run build"));

        String command = executeAndCapture(config);

        assertTrue(command.endsWith("sh -c " + LocalShell.quoteArg("npm install && npm run build")), command);
    }

    @Test
    void envsShouldBePassedAsDockerEnv() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "/home/deploy/ws/web");
        config.put("envs", List.of("NODE_ENV=production", "REGISTRY=registry.local"));
        config.put("command", List.of("npm run build"));

        String command = executeAndCapture(config);

        // Values are quoted per the current shell's semantics (bash single quotes / cmd double quotes, guarding spaces and special chars)
        assertTrue(command.contains("-e NODE_ENV=" + LocalShell.quoteArg("production")
                + " -e REGISTRY=" + LocalShell.quoteArg("registry.local")), command);
    }

    @Test
    void deployTagVariableShouldBeResolved() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "/home/deploy/ws/web");
        config.put("command", List.of("echo ${DEPLOY_TAG}"));

        String command = executeAndCapture(config);

        assertTrue(command.contains("echo v1.2.0"), command);
    }

    @Test
    void commandWithSingleQuoteShouldBeEscaped() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "/home/deploy/ws/web");
        config.put("command", List.of("echo 'hello'"));

        String command = executeAndCapture(config);

        // The inner command is quoted per the current shell's semantics (bash escapes single quotes as '\'', cmd wraps in double quotes)
        assertTrue(command.contains("sh -c " + LocalShell.quoteArg("echo 'hello'")), command);
    }

    @Test
    void invalidImageShouldBeRejected() {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "maven;rm -rf /");
        config.put("workspace", "/home/deploy/ws");
        config.put("command", List.of("mvn package"));

        assertThrows(IllegalArgumentException.class,
                () -> step.execute(buildContext(), buildStep(config), sink));
    }

    @Test
    void relativeWorkspaceShouldBeRejected() {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "relative/path");
        config.put("command", List.of("npm install"));

        assertThrows(IllegalArgumentException.class,
                () -> step.execute(buildContext(), buildStep(config), sink));
    }

    @Test
    void emptyCommandShouldBeRejected() {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "/home/deploy/ws");
        config.put("command", List.of());

        assertThrows(IllegalArgumentException.class,
                () -> step.execute(buildContext(), buildStep(config), sink));
    }

    @Test
    void malformedEnvShouldBeRejected() {
        Map<String, Object> config = new HashMap<>();
        config.put("image", "node:22");
        config.put("workspace", "/home/deploy/ws");
        config.put("envs", List.of("NO_EQUAL_SIGN"));
        config.put("command", List.of("npm install"));

        assertThrows(IllegalArgumentException.class,
                () -> step.execute(buildContext(), buildStep(config), sink));
    }

    @Test
    void posixQuoteShouldWrapPlainValue() {
        assertEquals("'plain-value'", LocalShell.posixQuote("plain-value"));
        assertEquals("'it'\\''s'", LocalShell.posixQuote("it's"));
    }

    @Test
    void cmdQuoteRejectsValuesItCannotRepresent() {
        assertEquals("\"D:\\build space\\ws\"", LocalShell.cmdQuote("D:\\build space\\ws"));
        assertThrows(IllegalArgumentException.class, () -> LocalShell.cmdQuote("a\"b"));
    }

    // ==================== Maven dependency-cache mounts (settings.xml localRepository parsing) ====================

    @TempDir
    Path tempDir;

    private File writeSettings(String localRepositoryDecl) throws Exception {
        File m2 = tempDir.resolve("home").resolve(".m2").toFile();
        assertTrue(m2.mkdirs() || m2.isDirectory());
        String xml = """
                <settings>
                  <!-- <localRepository>/ commented example </localRepository> -->
                %s
                </settings>
                """.formatted(localRepositoryDecl == null ? "" : "<localRepository>" + localRepositoryDecl + "</localRepository>");
        Files.writeString(m2.toPath().resolve("settings.xml"), xml);
        return m2;
    }

    @Test
    void customLocalRepositoryShouldBeMountedAndPropertyInjected() throws Exception {
        File home = tempDir.resolve("home").toFile();
        File customRepo = tempDir.resolve("mvnd-m2").toFile();
        assertTrue(customRepo.mkdirs());
        writeSettings(customRepo.getPath());

        StringBuilder docker = new StringBuilder();
        List<String> envPairs = new ArrayList<>();
        step.appendCacheMounts(docker, sink, envPairs, home.getPath());

        String command = docker.toString();
        assertTrue(command.contains(LocalShell.quote(customRepo.getPath() + ":/root/.m2/repository")), command);
        assertEquals(List.of("MAVEN_OPTS=" + LocalShell.quoteArg("-Dmaven.repo.local=/root/.m2/repository")), envPairs);
    }

    @Test
    void defaultLocalRepositoryShouldNotAddExtraRepoMount() throws Exception {
        File home = tempDir.resolve("home").toFile();
        writeSettings(null);

        StringBuilder docker = new StringBuilder();
        List<String> envPairs = new ArrayList<>();
        step.appendCacheMounts(docker, sink, envPairs, home.getPath());

        String command = docker.toString();
        assertTrue(command.contains(LocalShell.quote(new File(home, ".m2").getPath() + ":/root/.m2")), command);
        assertFalse(command.contains(":/root/.m2/repository"), command);
        // The property is injected even for the default repo: a Windows/custom path in settings.xml must not leak into the container as a relative path
        assertEquals(1, envPairs.size());
        assertTrue(envPairs.get(0).contains("-Dmaven.repo.local=/root/.m2/repository"), envPairs.toString());
    }

    @Test
    void userDefinedMavenOptsShouldNotBeOverridden() throws Exception {
        File home = tempDir.resolve("home").toFile();
        writeSettings(null);

        StringBuilder docker = new StringBuilder();
        List<String> envPairs = new ArrayList<>(List.of("MAVEN_OPTS='" + "-Xmx1g" + "'"));
        step.appendCacheMounts(docker, sink, envPairs, home.getPath());

        assertEquals(1, envPairs.size());
        assertFalse(String.join(" ", envPairs).contains("maven.repo.local"), envPairs.toString());
    }

    @Test
    void resolveLocalRepositoryShouldParseRealDeclarationAndSkipComments() throws Exception {
        File m2 = writeSettings("D:\\Program Files\\maven-mvnd-1.0.6-windows-amd64\\m2");
        assertEquals(new File("D:\\Program Files\\maven-mvnd-1.0.6-windows-amd64\\m2"),
                DockerRunStep.resolveLocalRepository(m2));
        // Falls back to the default repo when unset
        assertEquals(new File(m2, "repository"), DockerRunStep.resolveLocalRepository(writeSettings(null)));
    }
}
