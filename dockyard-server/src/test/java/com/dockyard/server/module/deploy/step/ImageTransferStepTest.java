package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.RecordingCommandRunner;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;

/**
 * Image direct-transfer step tests: same-machine short-circuit detection and skip conditions
 */
class ImageTransferStepTest {

    private static final String IMAGE = "ccr.local/demo/dockyard-server:latest";

    private CredentialCipher cipher;
    private TaskLogSink sink;

    @BeforeEach
    void setUp() {
        cipher = mock(CredentialCipher.class);
        sink = mock(TaskLogSink.class);
    }

    private StepContext context(RecordingCommandRunner target, DeployServer buildServer, boolean localTarget) {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("test-server");
        server.setHost("10.126.126.1");
        server.setSshPort(22);
        server.setSshUser("root");
        server.setIsLocal(localTarget ? 1 : 0);
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setDeployTag("latest");
        // Build-machine command channel: the size preview goes through it; it silently skips on no output without affecting the verdict
        return new StepContext(new RecordingCommandRunner(), target, server, service, task, "latest", null,
                new RecordingCommandRunner(), buildServer);
    }

    private DeployServer buildServer(String host, Integer port) {
        DeployServer builder = new DeployServer();
        builder.setId(2L);
        builder.setName("test-server");
        builder.setHost(host);
        builder.setSshPort(port);
        builder.setSshUser("root");
        return builder;
    }

    private PipelineStepDef streamStep() {
        Map<String, Object> config = new HashMap<>();
        config.put("imageName", IMAGE);
        config.put("transport", "stream");
        config.put("compress", true);
        PipelineStepDef def = new PipelineStepDef();
        def.setType("image_transfer");
        def.setName("image direct transfer");
        def.setConfig(config);
        return def;
    }

    /** Collects the log lines written by this step */
    private List<String> logged() {
        ArgumentCaptor<String> lines = ArgumentCaptor.forClass(String.class);
        verify(sink, atLeastOnce()).append(lines.capture());
        return lines.getAllValues();
    }

    @Test
    void sameMachineShouldCompareHostAndPortOnly() {
        assertTrue(ImageTransferStep.sameMachine("10.126.126.1", 22, "10.126.126.1", 22));
        // A different SSH user does not change docker daemon ownership; case and surrounding whitespace are normalized
        assertTrue(ImageTransferStep.sameMachine(" Build.Local ", 22, "build.local", 22));
        // Missing (or invalid 0) port compares as 22
        assertTrue(ImageTransferStep.sameMachine("10.0.0.1", null, "10.0.0.1", 0));
        assertTrue(ImageTransferStep.sameMachine("10.0.0.1", 22, "10.0.0.1", 22));

        assertFalse(ImageTransferStep.sameMachine("10.0.0.1", 22, "10.0.0.1", 2222));
        assertFalse(ImageTransferStep.sameMachine("10.0.0.1", 22, "10.0.0.2", 22));
        // Missing host always counts as different: better to transfer suspiciously than misjudge as the same machine and skip
        assertFalse(ImageTransferStep.sameMachine(null, 22, "10.0.0.1", 22));
        assertFalse(ImageTransferStep.sameMachine("", 22, "", 22));
        assertFalse(ImageTransferStep.sameMachine("  ", 22, "10.0.0.1", 22));
    }

    @Test
    void sameMachineWithImagePresentShouldSkipTransfer() throws Exception {
        RecordingCommandRunner target = new RecordingCommandRunner();
        ImageTransferStep step = new ImageTransferStep(cipher);

        step.execute(context(target, buildServer("10.126.126.1", 22), false), streamStep(), sink);

        // Only one inspect verification, no save/load and no transfer body
        assertEquals(List.of("docker image inspect " + IMAGE), target.commands());
        assertTrue(logged().stream().anyMatch(line -> line.contains("skipping the transfer")
                && line.contains("10.126.126.1:22")), logged().toString());
    }

    /**
     * When the machines are the same but the image is not found on the target (e.g. rootless docker,
     * DOCKER_HOST pointing elsewhere) the transfer must proceed anyway: a missed transfer leaves later
     * steps on a stale or missing image — far harder to diagnose than waiting a few extra minutes
     */
    @Test
    void sameMachineWithoutImageOnTargetShouldStillTransfer() {
        RecordingCommandRunner target = new RecordingCommandRunner().withExitCodes(1);
        ImageTransferStep step = new ImageTransferStep(cipher);

        // Reaching the later transfer-channel validation proves no skip happened (the test has no real SSH channel; this is how "transferring as usual" is asserted)
        assertThrows(IllegalStateException.class,
                () -> step.execute(context(target, buildServer("10.126.126.1", 22), false), streamStep(), sink));

        assertEquals(List.of("docker image inspect " + IMAGE), target.commands());
        assertTrue(logged().stream().anyMatch(line -> line.contains("transferring as usual")), logged().toString());
        assertFalse(logged().stream().anyMatch(line -> line.contains("skipping the transfer")), logged().toString());
    }

    /** The platform host as both build side and target side (no build machine configured + built-in local target record) short-circuits as well */
    @Test
    void platformLocalBuildToPlatformLocalTargetShouldSkip() throws Exception {
        RecordingCommandRunner target = new RecordingCommandRunner();
        ImageTransferStep step = new ImageTransferStep(cipher);

        step.execute(context(target, null, true), streamStep(), sink);

        assertEquals(List.of("docker image inspect " + IMAGE), target.commands());
        assertTrue(logged().stream().anyMatch(line -> line.contains("skipping the transfer")
                && line.contains("platform host")), logged().toString());
    }

    /** Different machines must not skip, and the extra verdict must not issue any command beyond the probe */
    @Test
    void differentMachinesShouldNotProbeNorSkip() {
        RecordingCommandRunner target = new RecordingCommandRunner();
        ImageTransferStep step = new ImageTransferStep(cipher);

        assertThrows(IllegalStateException.class,
                () -> step.execute(context(target, buildServer("10.0.0.9", 22), false), streamStep(), sink));

        assertTrue(target.isEmpty(), "no probing the target for the skip verdict on different machines: " + target.commands());
        assertFalse(logged().stream().anyMatch(line -> line.contains("skipping the transfer")), logged().toString());
    }

    /** No build machine configured with a remote target: the platform and the target are not the same thing, no skip verdict */
    @Test
    void platformBuildToRemoteTargetShouldNotSkip() {
        RecordingCommandRunner target = new RecordingCommandRunner();
        ImageTransferStep step = new ImageTransferStep(cipher);

        assertThrows(IllegalStateException.class,
                () -> step.execute(context(target, null, false), streamStep(), sink));

        assertTrue(target.isEmpty(), target.commands().toString());
        verify(sink, atLeastOnce()).append(anyString());
    }

    /**
     * Wording after a staged transfer leg is judged dead: stall detection unblocks by dropping the session,
     * so the raw JSch exception ("session is closed by application") cannot tell a truly dead link from
     * our own teardown
     */
    @Test
    void stalledSftpLegShouldNameTheLegAndTheBytes() {
        ImageTransferProgress p = new ImageTransferProgress(sink, 3, () -> { });
        p.countBytes(2048);
        p.tick(p.lastByteAt() + ImageTransferProgress.STALL_LIMIT_MS);
        assertTrue(p.stalled());

        String message = ImageTransferStep.stalledLeg(p, "upload").getMessage();

        assertTrue(message.contains("upload leg was aborted"), message);
        assertTrue(message.contains("2.0 KB sent so far"), message);
        assertTrue(message.contains("the SSH session has been closed"), message);
    }
}
