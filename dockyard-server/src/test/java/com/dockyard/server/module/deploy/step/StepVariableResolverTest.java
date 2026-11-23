package com.dockyard.server.module.deploy.step;

import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.RecordingCommandRunner;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Step variable resolution and safety-validation tests
 */
class StepVariableResolverTest {

    private StepContext ctx;
    private CredentialCipher cipher;

    @BeforeEach
    void setUp() {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("test-server");

        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");

        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setDeployTag("v1.2.0");

        ctx = new StepContext(new RecordingCommandRunner(), null, server, service, task, "v1.2.0", "test");
        cipher = mock(CredentialCipher.class);
    }

    @Test
    void resolveShouldReplaceAllPlaceholders() {
        String result = StepVariableResolver.resolve(
                "${SERVICE_NAME}:${DEPLOY_TAG}(${PROFILE})", ctx);
        assertEquals("dockyard-server:v1.2.0(test)", result);
    }

    @Test
    void resolveWithNullVariableShouldReplaceEmpty() {
        DeployTask task = new DeployTask();
        task.setId(101L);
        StepContext noProfileCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), ctx.service(), task, "latest", null);
        assertEquals("/data/", StepVariableResolver.resolve("/data/${PROFILE}", noProfileCtx));
    }

    @Test
    void resolveShouldRejectInjectedTag() {
        // A tag with semicolons or other illegal chars must be rejected (command-injection guard)
        DeployTask task = new DeployTask();
        task.setId(102L);
        task.setDeployTag("v1; rm -rf /");
        StepContext evilCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), ctx.service(), task, "v1; rm -rf /", null);

        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.resolve("${DEPLOY_TAG}", evilCtx));
    }

    @Test
    void decryptSecretShouldDecryptEncPrefixedValue() {
        when(cipher.decrypt(anyString())).thenReturn("mytoken");
        assertEquals("mytoken", StepVariableResolver.decryptSecret("enc:cipher-text", cipher));
    }

    @Test
    void decryptSecretShouldPassThroughPlainText() {
        assertEquals("plain-token", StepVariableResolver.decryptSecret("plain-token", cipher));
        assertEquals(null, StepVariableResolver.decryptSecret(null, cipher));
    }

    @Test
    void decryptSecretShouldRejectUndecryptable() {
        when(cipher.decrypt(anyString())).thenReturn(null);
        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.decryptSecret("enc:broken", cipher));
    }

    @Test
    void validateGitUrlShouldAcceptValidUrls() {
        StepVariableResolver.validateGitUrl("https://github.com/dockyard/demo.git", "repoUrl");
        StepVariableResolver.validateGitUrl("git@github.com:dockyard/demo.git", "repoUrl");
        StepVariableResolver.validateGitUrl("ssh://git@github.com/dockyard/demo.git", "repoUrl");
    }

    @Test
    void validateGitUrlShouldRejectInvalidUrl() {
        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.validateGitUrl("ftp://x", "repoUrl"));
        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.validateGitUrl(null, "repoUrl"));
    }

    @Test
    void maskTokenShouldHideSecretInUrl() {
        String url = "https://github.com/dockyard/demo.git";
        assertEquals("https://****@github.com/dockyard/demo.git",
                StepVariableResolver.maskToken(
                        StepVariableResolver.embedToken(url, "mytoken"), "mytoken"));
        // Returns as-is when the secret is empty or the URL has no secret
        assertEquals(url, StepVariableResolver.maskToken(url, null));
        assertEquals(url, StepVariableResolver.maskToken(url, "other"));
    }

    @Test
    void embedTokenShouldInsertTokenIntoHttpsUrl() {
        assertEquals("https://mytoken@github.com/dockyard/demo.git",
                StepVariableResolver.embedToken("https://github.com/dockyard/demo.git", "mytoken"));
        // No token / not-a-URL returns as-is
        assertEquals("https://github.com/dockyard/demo.git",
                StepVariableResolver.embedToken("https://github.com/dockyard/demo.git", null));
        assertEquals("not-a-url", StepVariableResolver.embedToken("not-a-url", "mytoken"));
    }

    @Test
    void validateImageNameShouldRejectInjection() {
        StepVariableResolver.validateImageName("registry.local:5000/gim/gateway:v1.2.0", "imageName");
        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.validateImageName("img; rm -rf /", "imageName"));
    }

    @Test
    void validateRelativePathShouldRejectAbsolutePath() {
        StepVariableResolver.validateRelativePath("docker/Dockerfile", "dockerfile");
        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.validateRelativePath("/etc/passwd", "dockerfile"));
    }

    @Test
    void encPrefixShouldBeExposed() {
        assertTrue("enc:".equals(StepVariableResolver.ENC_PREFIX));
    }

    @Test
    void serviceVariablesShouldBeReplaced() {
        DeployService service = new DeployService();
        service.setId(11L);
        service.setName("dockyard-server");
        service.setVariables("{\"REGISTRY\":\"registry.local\",\"MODULE\":\"gateway\"}");
        StepContext varCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), service, ctx.task(), "v1.2.0", "test");

        String result = StepVariableResolver.resolve("${REGISTRY}/gim/${MODULE}:${DEPLOY_TAG}", varCtx);
        assertEquals("registry.local/gim/gateway:v1.2.0", result);
    }

    @Test
    void unknownServiceVariableShouldBeLeftAsIs() {
        DeployService service = new DeployService();
        service.setId(12L);
        service.setName("dockyard-server");
        service.setVariables("{\"REGISTRY\":\"registry.local\"}");
        StepContext varCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), service, ctx.task(), "v1.2.0", "test");

        assertEquals("${UNKNOWN}", StepVariableResolver.resolve("${UNKNOWN}", varCtx));
    }

    @Test
    void injectedServiceVariableValueShouldBeRejected() {
        DeployService service = new DeployService();
        service.setId(13L);
        service.setName("dockyard-server");
        service.setVariables("{\"EVIL\":\"a;rm -rf /\"}");
        StepContext varCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), service, ctx.task(), "v1.2.0", "test");

        assertThrows(IllegalArgumentException.class,
                () -> StepVariableResolver.resolve("${EVIL}", varCtx));
    }

    @Test
    void serviceVariableWithPathOrHostValueShouldResolve() {
        // Variable values may carry path/repo-address-like chars (consistent with save validation)
        DeployService service = new DeployService();
        service.setId(16L);
        service.setName("dockyard-server");
        service.setVariables("{\"BASE_DIR\":\"/opt/gim/app\",\"REGISTRY\":\"registry.local:5000\"}");
        StepContext varCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), service, ctx.task(), "v1.2.0", "test");

        assertEquals("/opt/gim/app/conf", StepVariableResolver.resolve("${BASE_DIR}/conf", varCtx));
        assertEquals("registry.local:5000/gim/gateway",
                StepVariableResolver.resolve("${REGISTRY}/gim/gateway", varCtx));
    }

    @Test
    void brokenVariablesJsonShouldThrow() {
        DeployService service = new DeployService();
        service.setId(14L);
        service.setName("dockyard-server");
        service.setVariables("not-json");
        StepContext varCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), service, ctx.task(), "v1.2.0", "test");

        assertThrows(IllegalStateException.class,
                () -> StepVariableResolver.resolve("${ANY}", varCtx));
    }

    @Test
    void builtinVariableShouldWinOverServiceVariable() {
        // Built-in variables win: a service variable with the same name never takes effect (save blocks the same name; this is the fallback)
        DeployService service = new DeployService();
        service.setId(15L);
        service.setName("dockyard-server");
        service.setVariables("{\"DEPLOY_TAG\":\"hacked\"}");
        StepContext varCtx = new StepContext(new RecordingCommandRunner(), null,
                new DeployServer(), service, ctx.task(), "v1.2.0", "test");

        String result = StepVariableResolver.resolve("${DEPLOY_TAG}", varCtx);
        assertEquals("v1.2.0", result);
    }
}
