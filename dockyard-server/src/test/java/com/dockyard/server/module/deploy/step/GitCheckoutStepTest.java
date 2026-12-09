package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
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
 * Source-checkout step tests: command assembly (POSIX/Windows branches), token embedding, log masking,
 * per-machine proxy
 */
class GitCheckoutStepTest {

    private static final String WORKSPACE = "/home/dockyard/workspace";
    private static final String REPO_URL = "https://github.com/dockyard/demo.git";
    private static final String TOKEN = "ghp_secret_token";
    private static final String PROXY = "http://192.168.1.10:7890";

    /** Build-machine command channel (source checkout is a build-side step) */
    private RecordingCommandRunner buildRunner;
    private LogStreamService logStreamService;
    private TaskLogSink sink;
    private DeployServerManager serverManager;
    private GitCheckoutStep step;

    @BeforeEach
    void setUp() {
        buildRunner = new RecordingCommandRunner();
        CredentialCipher cipher = mock(CredentialCipher.class);
        when(cipher.decrypt(anyString())).thenReturn(TOKEN);
        logStreamService = mock(LogStreamService.class);
        sink = new TaskLogSink(1L, mock(DeployTaskLogRepository.class), logStreamService);
        serverManager = mock(DeployServerManager.class);
        step = new GitCheckoutStep(cipher,
                mock(com.dockyard.server.module.credential.service.CredentialResolver.class), serverManager);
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

        // Idempotent sequence: init + remote add/set-url + fetch + checkout -B, tolerating a non-empty workspace
        assertTrue(command.contains("mkdir -p '" + WORKSPACE + "'"), command);
        assertTrue(command.contains("git init -q"), command);
        assertTrue(command.contains("git remote add origin 'https://" + TOKEN + "@github.com/dockyard/demo.git'"),
                command);
        assertTrue(command.contains("|| git remote set-url origin"), command);
        assertTrue(command.contains("fetch -q origin main"), command);
        assertTrue(command.contains("git checkout -q -f -B main FETCH_HEAD"), command);
        // The trailing log line is the step's only visible output, proving which commit landed
        assertTrue(command.contains("git checkout -q -f -B main FETCH_HEAD && git log -1 --oneline"), command);
        // No plain clone into the directory (the source of the "not an empty directory" failure)
        assertFalse(command.contains("git clone"), command);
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
                        + " && git init -q"
                        + " && (git remote add origin '" + REPO_URL + "' || git remote set-url origin '" + REPO_URL + "')"
                        + " && git -c 'http.lowSpeedLimit=1000' -c 'http.lowSpeedTime=30' fetch -q origin main"
                        + " && git checkout -q -f -B main FETCH_HEAD"
                        + " && git log -1 --oneline",
                command);
    }

    @Test
    void windowsBackslashWorkspaceUsesCmdSyntax() {
        String command = GitCheckoutStep.checkoutCommand("D:\\build\\ws", "main", REPO_URL);
        assertEquals("if not exist \"D:\\build\\ws\" mkdir \"D:\\build\\ws\" && cd /d \"D:\\build\\ws\""
                        + " && git init -q"
                        + " && (git remote add origin \"" + REPO_URL + "\" || git remote set-url origin \"" + REPO_URL + "\")"
                        + " && git -c \"http.lowSpeedLimit=1000\" -c \"http.lowSpeedTime=30\" fetch -q origin main"
                        + " && git checkout -q -f -B main FETCH_HEAD"
                        + " && git log -1 --oneline",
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
        assertTrue(command.contains("git remote add origin '" + url + "'"), command);
    }

    /** Context with a separate build machine (the failure hint needs the execution location and run user) */
    private StepContext remoteBuildContext() {
        return remoteBuildContext(null);
    }

    /** Build machine with an optional outbound proxy configured on the machine record */
    private StepContext remoteBuildContext(String gitProxy) {
        DeployServer buildServer = new DeployServer();
        buildServer.setId(2L);
        buildServer.setName("test-server");
        buildServer.setSshUser("ubuntu");
        buildServer.setHost("10.126.126.1");
        buildServer.setSshPort(22);
        buildServer.setGitProxy(gitProxy);
        return new StepContext(buildRunner, mock(SshCommandRunner.class), new DeployServer(),
                new DeployService(), new DeployTask(), "v1.2.0", null, buildRunner, buildServer);
    }

    /** Build-machine proxy reaches git as per-invocation config (nothing written to the workspace) */
    @Test
    void posixFetchCarriesMachineProxy() {
        String command = GitCheckoutStep.checkoutCommand("/data/build/ws", "main", REPO_URL, PROXY);

        assertTrue(command.contains("git -c 'http.proxy=" + PROXY + "' -c 'https.proxy=" + PROXY + "'"), command);
        assertTrue(command.contains("fetch -q origin main"), command);
    }

    @Test
    void windowsFetchCarriesMachineProxy() {
        String command = GitCheckoutStep.checkoutCommand("D:\\build\\ws", "main", REPO_URL, PROXY);

        assertTrue(command.contains("git -c \"http.proxy=" + PROXY + "\" -c \"https.proxy=" + PROXY + "\""), command);
    }

    /** clean=true appends git clean -ffd after checkout (before the log line) on both shells */
    @Test
    void cleanFlagAppendsGitCleanAfterCheckout() {
        String posix = GitCheckoutStep.checkoutCommand("/data/build/ws", "main", REPO_URL, null, true);
        assertTrue(posix.contains("FETCH_HEAD && git clean -ffd && git log -1 --oneline"), posix);

        String windows = GitCheckoutStep.checkoutCommand("D:\\build\\ws", "main", REPO_URL, null, true);
        assertTrue(windows.contains("FETCH_HEAD && git clean -ffd && git log -1 --oneline"), windows);
    }

    /** Default (clean=false) must NOT clean, keeping caches and avoiding a behavior change for existing pipelines */
    @Test
    void cleanOffByDefault() {
        assertFalse(GitCheckoutStep.checkoutCommand("/data/build/ws", "main", REPO_URL, null, false)
                .contains("git clean"));
        assertFalse(GitCheckoutStep.checkoutCommand("/data/build/ws", "main", REPO_URL)
                .contains("git clean"));
    }

    @Test
    void buildMachineProxyIsAppliedAndAnnounced() throws Exception {
        step.execute(remoteBuildContext(PROXY), buildStep("enc:cipher"), sink);

        assertTrue(buildRunner.last().contains("http.proxy=" + PROXY), buildRunner.last());
        // The proxy carries no credentials, so showing it is what lets a failure be attributed to it
        ArgumentCaptor<DeployTaskLog> captor = ArgumentCaptor.forClass(DeployTaskLog.class);
        verify(logStreamService, atLeastOnce()).broadcast(captor.capture());
        assertTrue(captor.getAllValues().stream()
                        .anyMatch(l -> l.getContent().contains("[via proxy " + PROXY + "]")),
                captor.getAllValues().toString());
    }

    /**
     * A proxy address only means something on the machine opening the connection: 127.0.0.1 configured on
     * the platform host must not be handed to a remote build machine, which would reach its own loopback
     */
    @Test
    void buildMachineWithoutProxyNeverBorrowsThePlatformOne() throws Exception {
        DeployServer platformHost = new DeployServer();
        platformHost.setGitProxy(PROXY);
        when(serverManager.findLocal()).thenReturn(platformHost);

        step.execute(remoteBuildContext(null), buildStep("enc:cipher"), sink);

        assertFalse(buildRunner.last().contains("http.proxy"), buildRunner.last());
    }

    /** With no build machine the checkout runs on the platform host, so its record's proxy applies */
    @Test
    void platformHostBuildUsesThePlatformProxy() throws Exception {
        DeployServer platformHost = new DeployServer();
        platformHost.setGitProxy("http://127.0.0.1:7890");
        when(serverManager.findLocal()).thenReturn(platformHost);

        step.execute(buildContext(), buildStep("enc:cipher"), sink);

        assertTrue(buildRunner.last().contains("http.proxy=http://127.0.0.1:7890"), buildRunner.last());
    }

    /** An internet proxy must not intercept an in-house GitLab on a private address (same boundary as the JVM non-proxy list) */
    @Test
    void privateRepoHostSkipsTheProxy() throws Exception {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("git_checkout");
        def.setName("source checkout");
        def.setConfig(Map.of(
                "repoUrl", "https://192.168.1.20/git/demo.git",
                "branch", "main",
                "workspace", WORKSPACE));

        step.execute(remoteBuildContext(PROXY), def, sink);

        assertFalse(buildRunner.last().contains("http.proxy"), buildRunner.last());
        ArgumentCaptor<DeployTaskLog> captor = ArgumentCaptor.forClass(DeployTaskLog.class);
        verify(logStreamService, atLeastOnce()).broadcast(captor.capture());
        assertTrue(captor.getAllValues().stream()
                        .anyMatch(l -> l.getContent().contains("is a local address")),
                captor.getAllValues().toString());
    }

    /** Only real private ranges are skipped; a hostname that merely looks like one still goes through the proxy */
    @Test
    void publicHostNamedLikeAPrivateAddressStillUsesTheProxy() throws Exception {
        PipelineStepDef def = new PipelineStepDef();
        def.setType("git_checkout");
        def.setName("source checkout");
        def.setConfig(Map.of(
                "repoUrl", "https://10-gitlab.example.com/git/demo.git",
                "branch", "main",
                "workspace", WORKSPACE));

        step.execute(remoteBuildContext(PROXY), def, sink);

        assertTrue(buildRunner.last().contains("http.proxy=" + PROXY), buildRunner.last());
    }

    /** A stored value that is not a plain URL is refused rather than interpolated into the command */
    @Test
    void malformedProxyIsRejectedBeforeBuildingTheCommand() {
        StepContext ctx = remoteBuildContext("http://evil.example.com; rm -rf /");

        assertThrows(IllegalArgumentException.class, () -> step.execute(ctx, buildStep("enc:cipher"), sink));
        assertTrue(buildRunner.isEmpty());
    }

    /**
     * An authenticated proxy is legitimate (both the git and the JGit path support it), so it must reach
     * git intact - while every line the task log can show keeps the password hidden
     */
    @Test
    void authenticatedProxyIsAppliedButMaskedInLogs() throws Exception {
        String proxy = "http://proxyuser:proxypass@10.0.0.9:3128";

        step.execute(remoteBuildContext(proxy), buildStep("enc:cipher"), sink);

        assertTrue(buildRunner.last().contains("http.proxy=" + proxy), buildRunner.last());
        ArgumentCaptor<DeployTaskLog> captor = ArgumentCaptor.forClass(DeployTaskLog.class);
        verify(logStreamService, atLeastOnce()).broadcast(captor.capture());
        List<DeployTaskLog> lines = captor.getAllValues();
        assertTrue(lines.stream().anyMatch(l -> l.getContent().contains("http://****@10.0.0.9:3128")),
                lines.toString());
        lines.forEach(l -> assertFalse(l.getContent().contains("proxypass"),
                "the log must not carry the proxy password: " + l.getContent()));
    }

    /**
     * The announcement line is what tells a user where the code was pulled from. Losing it on the
     * no-proxy path (the regression this locks) makes the log start straight at the command.
     */
    @Test
    void checkoutIsAnnouncedOnceWithoutAProxy() throws Exception {
        step.execute(remoteBuildContext(null), buildStep("enc:cipher"), sink);

        ArgumentCaptor<DeployTaskLog> captor = ArgumentCaptor.forClass(DeployTaskLog.class);
        verify(logStreamService, atLeastOnce()).broadcast(captor.capture());
        List<String> headers = captor.getAllValues().stream()
                .map(DeployTaskLog::getContent)
                .filter(c -> c.startsWith(">>> Checkout source"))
                .toList();
        assertEquals(1, headers.size(), captor.getAllValues().toString());
        assertTrue(headers.get(0).contains("https://****@github.com/dockyard/demo.git @ main"), headers.get(0));
        assertFalse(headers.get(0).contains("proxy"), headers.get(0));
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
