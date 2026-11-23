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
import com.dockyard.server.domain.entity.DeployTaskLog;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.atLeastOnce;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Source-checkout step tests: command assembly (POSIX/Windows branches), token embedding and log masking
 */
class GitCheckoutStepTest {

    private static final String WORKSPACE = "/home/dockyard/workspace";
    private static final String REPO_URL = "https://github.com/dockyard/demo.git";
    private static final String TOKEN = "ghp_secret_token";

    /** Build-machine command channel (source checkout is a build-side step) */
    private RecordingCommandRunner buildRunner;
    private LogStreamService logStreamService;
    private TaskLogSink sink;
    private GitCheckoutStep step;

    @BeforeEach
    void setUp() {
        buildRunner = new RecordingCommandRunner();
        CredentialCipher cipher = mock(CredentialCipher.class);
        when(cipher.decrypt(anyString())).thenReturn(TOKEN);
        logStreamService = mock(LogStreamService.class);
        sink = new TaskLogSink(1L, mock(DeployTaskLogRepository.class), logStreamService);
        step = new GitCheckoutStep(cipher,
                mock(com.dockyard.server.module.credential.service.CredentialResolver.class));
    }

    private StepContext buildContext() {
        DeployServer server = new DeployServer();
        server.setId(1L);
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setDeployTag("v1.2.0");
        return new StepContext(buildRunner, mock(SshCommandRunner.class), server, service, task, "v1.2.0", null);
    }

    private PipelineStepDef buildStep(String token) {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("git_checkout");
        def.setName("source checkout");
        def.setConfig(Map.of(
                "repoUrl", REPO_URL,
                "branch", "main",
                "workspace", WORKSPACE,
                "token", token));
        return def;
    }

    @Test
    void shouldAssembleCloneAndUpdateCommand() throws Exception {
        step.execute(buildContext(), buildStep("enc:cipher"), sink);

        String command = buildRunner.last();

        // Both paths in one command: fetch + reset when .git exists, clone otherwise
        assertTrue(command.contains("mkdir -p '" + WORKSPACE + "'"), command);
        assertTrue(command.contains("if [ -d .git ]"), command);
        assertTrue(command.contains("git fetch --all"), command);
        assertTrue(command.contains("git checkout main"), command);
        assertTrue(command.contains("git reset --hard origin/main"), command);
        assertTrue(command.contains("git clone --branch main 'https://" + TOKEN + "@github.com/dockyard/demo.git'"),
                command);
    }

    @Test
    void shouldEmbedTokenIntoCommandButMaskInDisplay() throws Exception {
        step.execute(buildContext(), buildStep("enc:cipher"), sink);

        // The actual command embeds the token
        assertTrue(buildRunner.last().contains(TOKEN + "@github.com"), buildRunner.last());

        // Masked display line: contains **** and never the raw token
        ArgumentCaptor<DeployTaskLog> logCaptor = ArgumentCaptor.forClass(DeployTaskLog.class);
        verify(logStreamService, atLeastOnce()).broadcast(logCaptor.capture());
        List<DeployTaskLog> lines = logCaptor.getAllValues();
        boolean hasMaskedDisplay = lines.stream()
                .anyMatch(l -> l.getContent().startsWith("$ ")
                        && l.getContent().contains("https://****@github.com"));
        assertTrue(hasMaskedDisplay, "a masked command display line is expected");
        lines.forEach(l -> assertFalse(l.getContent().contains(TOKEN), "the log must not carry the raw token"));
    }

    @Test
    void shouldWorkWithoutToken() throws Exception {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("git_checkout");
        def.setName("source checkout");
        def.setConfig(Map.of(
                "repoUrl", REPO_URL,
                "branch", "main",
                "workspace", WORKSPACE));
        step.execute(buildContext(), def, sink);

        // Without a token the command carries no @-embedding
        assertFalse(buildRunner.last().contains("@github.com"), buildRunner.last());
    }

    @Test
    void posixWorkspaceUsesBashSyntax() {
        String command = GitCheckoutStep.checkoutCommand("/data/build/ws", "main", REPO_URL);
        assertEquals("mkdir -p '/data/build/ws' && cd '/data/build/ws'"
                        + " && (if [ -d .git ]; then git fetch --all && git checkout main"
                        + " && git reset --hard origin/main"
                        + "; else git clone --branch main '" + REPO_URL + "' .; fi)",
                command);
    }

    @Test
    void windowsBackslashWorkspaceUsesCmdSyntax() {
        String command = GitCheckoutStep.checkoutCommand("D:\\build\\ws", "main", REPO_URL);
        assertEquals("if not exist \"D:\\build\\ws\" mkdir \"D:\\build\\ws\" && cd /d \"D:\\build\\ws\""
                        + " && (if exist .git (git fetch --all && git checkout main"
                        + " && git reset --hard origin/main)"
                        + " else (git clone --branch main \"" + REPO_URL + "\" .))",
                command);
    }

    @Test
    void windowsForwardSlashWorkspaceNormalized() {
        String command = GitCheckoutStep.checkoutCommand("D:/build/ws", "main", REPO_URL);
        assertTrue(command.startsWith("if not exist \"D:\\build\\ws\" mkdir \"D:\\build\\ws\""),
                "a forward-slash workspace is normalized to backslashes: " + command);
    }

    @Test
    void windowsWorkspaceWithSpacesStillQuoted() {
        String command = GitCheckoutStep.checkoutCommand("D:\\build space\\ws", "main", REPO_URL);
        assertTrue(command.contains("\"D:\\build space\\ws\""), command);
    }

    @Test
    void posixWorkspaceAndTokenUrlStaySingleArgument() {
        String url = "https://x:tk&1@github.com/dockyard/demo.git";
        String command = GitCheckoutStep.checkoutCommand("/data/build ws", "main", url);
        assertTrue(command.contains("mkdir -p '/data/build ws' && cd '/data/build ws'"), command);
        assertTrue(command.contains("git clone --branch main '" + url + "' ."), command);
    }

    /** Context with a separate build machine (the failure hint needs the execution location and run user) */
    private StepContext remoteBuildContext() {
        DeployServer buildServer = new DeployServer();
        buildServer.setId(2L);
        buildServer.setName("test-server");
        buildServer.setSshUser("ubuntu");
        buildServer.setHost("10.126.126.1");
        buildServer.setSshPort(22);
        return new StepContext(buildRunner, mock(SshCommandRunner.class), new DeployServer(),
                new DeployService(), new DeployTask(), "v1.2.0", null, buildRunner, buildServer);
    }

    @Test
    void permissionDeniedFailureBecomesActionable() {
        buildRunner.withOutput("mkdir: 无法创建目录 \"/home/dockyard/workspace\": 权限不够")
                .withDefaultExit(1);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> step.execute(remoteBuildContext(), buildStep("enc:cipher"), sink));

        // Not just an exit code: the hint must carry the execution location, the raw error line and the fix
        assertTrue(failure.getMessage().contains("likely insufficient permissions"), failure.getMessage());
        assertTrue(failure.getMessage().contains("build machine test-server (ubuntu@10.126.126.1:22)"),
                failure.getMessage());
        assertTrue(failure.getMessage().contains("权限不够"), failure.getMessage());
        assertTrue(failure.getMessage().contains("pre-create the directory"), failure.getMessage());
    }

    @Test
    void ordinaryFailureKeepsPlainMessage() {
        buildRunner.withOutput("fatal: repository 'https://github.com/dockyard/nope.git/' not found")
                .withDefaultExit(1);

        IllegalStateException failure = assertThrows(IllegalStateException.class,
                () -> step.execute(remoteBuildContext(), buildStep("enc:cipher"), sink));

        assertEquals("Command execution failed (exit code 1)", failure.getMessage());
    }
}
