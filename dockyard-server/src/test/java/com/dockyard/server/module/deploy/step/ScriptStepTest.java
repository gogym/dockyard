package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.RecordingCommandRunner;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Custom script step tests: work-dir prefix (an SSH channel has no working-directory concept, so cd is
 * prepended explicitly)
 */
class ScriptStepTest {

    private static final String WORK_DIR = "/home/ubuntu/dockyard";
    private static final String CD_GUARD = "cd '" + WORK_DIR + "' || { echo '>>> Failed to enter the workspace dir: "
            + WORK_DIR + "'; exit 1; }; ";

    private RecordingCommandRunner localRunner;
    /** Build-machine command channel (build-side commands go here when a separate build machine is configured) */
    private RecordingCommandRunner buildRunner;
    private ScriptStep step;
    private TaskLogSink sink;

    @BeforeEach
    void setUp() {
        localRunner = new RecordingCommandRunner();
        buildRunner = new RecordingCommandRunner();
        sink = new TaskLogSink(1L, mock(DeployTaskLogRepository.class), mock(LogStreamService.class));
        step = new ScriptStep(mock(CredentialCipher.class));
    }

    private StepContext remoteBuildContext() {
        DeployServer buildServer = new DeployServer();
        buildServer.setId(2L);
        buildServer.setName("test-server");
        buildServer.setSshUser("ubuntu");
        buildServer.setHost("10.126.126.1");
        buildServer.setSshPort(22);
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setDeployTag("v1.2.0");
        return new StepContext(localRunner, mock(SshCommandRunner.class), new DeployServer(),
                service, task, "v1.2.0", "test", buildRunner, buildServer);
    }

    private PipelineStepDef stepDef(Map<String, Object> config) {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("script");
        def.setName("custom script");
        def.setConfig(config);
        return def;
    }

    /**
     * A failed cd must terminate the session: with {@code cd ws && cmd}, semicolons in the command let &&
     * guard only the first statement, the rest still execute in the login user's home (Maven then reports
     * missing reactor modules, hiding the real cause)
     */
    @Test
    void workDirShouldGuardEveryStatementInOneCommand() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("where", "build");
        config.put("workDir", WORK_DIR);
        config.put("commands", List.of("mvn -v; ls -al", "echo done"));

        step.execute(remoteBuildContext(), stepDef(config), sink);

        List<String> commands = buildRunner.commands();
        assertEquals(2, commands.size());
        assertEquals(CD_GUARD + "mvn -v; ls -al", commands.get(0));
        assertEquals(CD_GUARD + "echo done", commands.get(1));
    }

    @Test
    void commandWithoutWorkDirShouldRunAsIs() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("where", "build");
        config.put("commands", List.of("uname -a"));

        step.execute(remoteBuildContext(), stepDef(config), sink);

        assertEquals("uname -a", buildRunner.last());
    }

    /** where defaults to local: the platform-host channel; the dir prefix carries the same termination guard */
    @Test
    void defaultWhereShouldRunOnPlatformLocalRunner() throws Exception {
        Map<String, Object> config = new HashMap<>();
        config.put("workDir", WORK_DIR);
        config.put("commands", List.of("ls"));

        step.execute(remoteBuildContext(), stepDef(config), sink);

        assertTrue(buildRunner.isEmpty());
        assertEquals(1, localRunner.commands().size());
        assertTrue(localRunner.last().startsWith(CD_GUARD), localRunner.last());
        assertTrue(localRunner.last().endsWith("}; ls"), localRunner.last());
    }
}
