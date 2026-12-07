package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.RecordingCommandRunner;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Compose-deploy step tests (migrated from DockerComposeFlowTest; SshExecutor is mocked to capture commands
 * and verify assembly)
 */
class ComposeDeployStepTest {

    private static final String DEPLOY_DIR = "/home/dockyard";

    /** Target-server command channel (deploy-type steps all run through it) */
    private SshCommandRunner remoteRunner;
    private ComposeDeployStep step;

    @BeforeEach
    void setUp() {
        remoteRunner = mock(SshCommandRunner.class);
        step = new ComposeDeployStep(mock(CredentialCipher.class));
        sink = new TaskLogSink(1L, mock(DeployTaskLogRepository.class), mock(LogStreamService.class));
    }

    private TaskLogSink sink;

    private StepContext buildContext(String action, String tagEnvKey, String tag, String profile) {
        return buildContext(action, tagEnvKey, tag, profile, null);
    }

    private StepContext buildContext(String action, String tagEnvKey, String tag, String profile, String jvmOpts) {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("test-server");
        server.setStatus(1);

        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        service.setDeployType("docker_compose");
        service.setDeployDir(DEPLOY_DIR);
        service.setTagEnvKey(tagEnvKey);

        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setAction(action);
        task.setDeployTag(tag);
        task.setProfile(profile);
        task.setJvmOpts(jvmOpts);

        return new StepContext(new RecordingCommandRunner(), remoteRunner, server, service, task, tag, profile);
    }

    private PipelineStepDef buildStep() {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("compose_deploy");
        def.setName("compose deploy");
        def.setConfig(Map.of("deployDir", DEPLOY_DIR));
        return def;
    }

    private PipelineStepDef buildStepSkipPull() {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("compose_deploy");
        def.setName("compose deploy");
        def.setConfig(Map.of("deployDir", DEPLOY_DIR, "skipPull", true));
        return def;
    }

    private PipelineStepDef buildStepProfileEnvFile() {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("compose_deploy");
        def.setName("compose deploy");
        def.setConfig(Map.of("deployDir", DEPLOY_DIR, "profileEnvFile", true));
        return def;
    }

    @Test
    void updateShouldComposeFullCommandChain() throws Exception {
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "v1.2.0", null), buildStep(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        // Deploy-dir precheck (test -d) plus stop/remove, pull, start: 4 calls in total
        verify(remoteRunner, times(4)).run(commandCaptor.capture(), any());

        List<String> commands = commandCaptor.getAllValues();
        assertTrue(commands.get(0).startsWith("test -d '" + DEPLOY_DIR + "'"), commands.get(0));
        String expectedPrefix = "cd '" + DEPLOY_DIR + "'"
                + " && set -a && . ./.env && set +a"
                + " && export GATEWAY_IMAGE_TAG=v1.2.0";
        // Step 1: stop and remove the old containers (failures tolerated)
        assertTrue(commands.get(1).startsWith(expectedPrefix + " && (docker compose stop dockyard-server || true)"),
                commands.get(1));
        assertTrue(commands.get(1).contains("docker compose rm -f dockyard-server || true"), commands.get(1));
        // Step 2: pull the image
        assertTrue(commands.get(2).contains(" && docker compose pull dockyard-server"), commands.get(2));
        // Step 3: start the service
        assertTrue(commands.get(3).endsWith(" && docker compose up -d dockyard-server"), commands.get(3));
    }

    @Test
    void updateWithProfileShouldExportSpringProfile() throws Exception {
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "latest", "test"), buildStep(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        verify(remoteRunner, times(4)).run(commandCaptor.capture(), any());
        String prefix = "cd '" + DEPLOY_DIR + "'"
                + " && set -a && . ./.env && set +a"
                + " && export SPRING_PROFILES_ACTIVE=test"
                + " && export GATEWAY_IMAGE_TAG=latest";
        assertTrue(commandCaptor.getAllValues().get(1).startsWith(prefix),
                commandCaptor.getAllValues().get(1));
    }

    @Test
    void stopActionShouldRunSingleCommand() throws Exception {
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("stop", null, "latest", null), buildStep(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        // Deploy-dir precheck (test -d) plus stop: 2 calls in total
        verify(remoteRunner, times(2)).run(commandCaptor.capture(), any());
        assertTrue(commandCaptor.getAllValues().get(1).contains("docker compose stop dockyard-server"),
                commandCaptor.getAllValues().get(1));
    }

    @Test
    void skipPullShouldStartWithoutPullCommand() throws Exception {
        // The image was delivered straight to the target by image_transfer; pull would fail because the registry lacks that version, so with skipPull only stop/start run
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "v1.2.0", null), buildStepSkipPull(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        // Deploy-dir precheck (test -d) plus stop/start: 3 calls in total
        verify(remoteRunner, times(3)).run(commandCaptor.capture(), any());
        List<String> commands = commandCaptor.getAllValues();
        assertTrue(commands.stream().noneMatch(c -> c.contains("docker compose pull")), commands.toString());
        assertTrue(commands.get(2).endsWith(" && docker compose up -d dockyard-server"), commands.get(2));
    }

    @Test
    void failedStepShouldAbort() throws Exception {
        // A pull failure (step 2) must throw and abort: step 1 succeeds, later calls return 1
        when(remoteRunner.run(anyString(), any()))
                .thenReturn(0)
                .thenReturn(1);

        assertThrows(IllegalStateException.class,
                () -> step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "v1.2.0", null), buildStep(), sink));
    }

    @Test
    void invalidTagEnvKeyShouldBeRejected() throws Exception {
        // A variable name with illegal chars in the service config must be rejected (injection guard)
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        assertThrows(IllegalArgumentException.class, () -> step.execute(
                buildContext("update", "GATEWAY_IMAGE_TAG; rm -rf /", "latest", null), buildStep(), sink));
    }

    @Test
    void jvmOptsShouldBeExportedAsJavaToolOptions() throws Exception {
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "v1.2.0", null,
                "-Xms512m -Xmx1g"), buildStep(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        verify(remoteRunner, times(4)).run(commandCaptor.capture(), any());
        String up = commandCaptor.getAllValues().get(3);
        assertTrue(up.contains("export JAVA_TOOL_OPTIONS='-Xms512m -Xmx1g'"), up);
        assertTrue(up.endsWith(" && docker compose up -d dockyard-server"), up);
    }

    @Test
    void unsafeJvmOptsShouldBeRejected() {
        // JVM opts of existing tasks may predate the request-DTO charset tightening; execution time must still block concatenation injection
        assertThrows(IllegalArgumentException.class, () -> step.execute(
                buildContext("update", null, "latest", null, "-Xmx1g; shutdown"), buildStep(), sink));
    }

    @Test
    void profileEnvFileEnabledShouldLayerProfileOverlay() throws Exception {
        // profileEnvFile=true + profile=test: base .env is sourced, then .env.test is guarded by test -f
        // and sourced on top so profile keys win (Spring-style layering)
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "latest", "test"), buildStepProfileEnvFile(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        verify(remoteRunner, times(4)).run(commandCaptor.capture(), any());
        String stopCommand = commandCaptor.getAllValues().get(1);
        assertTrue(stopCommand.contains("set -a && . ./.env"), stopCommand);
        assertTrue(stopCommand.contains("test -f ./.env.test"), stopCommand);
        assertTrue(stopCommand.contains("exit 43"), stopCommand);
        assertTrue(stopCommand.contains("&& . ./.env.test && set +a"), stopCommand);
        assertTrue(stopCommand.contains("export SPRING_PROFILES_ACTIVE=test"), stopCommand);
    }

    @Test
    void profileEnvFileDisabledShouldNotReferenceOverlay() throws Exception {
        // Default (profileEnvFile unset) must keep the legacy behavior: only .env, no .env.test reference
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        step.execute(buildContext("update", "GATEWAY_IMAGE_TAG", "latest", "test"), buildStep(), sink);

        ArgumentCaptor<String> commandCaptor = ArgumentCaptor.forClass(String.class);
        verify(remoteRunner, times(4)).run(commandCaptor.capture(), any());
        String stopCommand = commandCaptor.getAllValues().get(1);
        assertTrue(stopCommand.contains("set -a && . ./.env && set +a"), stopCommand);
        assertTrue(!stopCommand.contains(".env.test"), stopCommand);
    }

    @Test
    void missingProfileEnvFileShouldFailStep() throws Exception {
        // The strict guard lives inside the composed command; a non-zero exit from the runner
        // (test -f fails -> exit 43) must abort the step rather than fall back to the base config
        when(remoteRunner.run(anyString(), any()))
                .thenReturn(0)   // test -d precheck
                .thenReturn(43); // stop command aborts because .env.test is missing

        assertThrows(IllegalStateException.class, () -> step.execute(
                buildContext("update", "GATEWAY_IMAGE_TAG", "latest", "test"), buildStepProfileEnvFile(), sink));
    }

    @Test
    void illegalProfileShouldBeRejectedBeforeLayering() throws Exception {
        // A profile with path-traversal chars must be rejected before it is interpolated into the file name
        when(remoteRunner.run(anyString(), any())).thenReturn(0);

        assertThrows(IllegalArgumentException.class, () -> step.execute(
                buildContext("update", null, "latest", "test/../../etc"), buildStepProfileEnvFile(), sink));
    }
}
