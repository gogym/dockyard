package com.dockyard.server.module.webhook.service;

import com.dockyard.server.module.deploy.service.DeployTaskManager;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.trigger.service.TriggerMonitorService;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Webhook trigger tests: token lookup / branch matching / tag used as deploy tag / conflict skip
 */
@ExtendWith(MockitoExtension.class)
class WebhookTriggerServiceTest {

    @Mock
    private DeployServiceRepository serviceRepository;
    @Mock
    private DeployServerRepository serverRepository;
    @Mock
    private DeployTaskManager taskManager;
    @Mock
    private TriggerMonitorService triggerMonitorService;

    private WebhookTriggerService service;

    @BeforeEach
    void setUp() {
        service = new WebhookTriggerService(serviceRepository, serverRepository, taskManager, triggerMonitorService);
    }

    private DeployService buildService() {
        DeployService deployService = new DeployService();
        deployService.setId(10L);
        deployService.setName("dockyard-server");
        deployService.setWebhookEnabled(1);
        deployService.setStatus(1);
        deployService.setDefaultServerId(1L);
        deployService.setDefaultTag("latest");
        return deployService;
    }

    private DeployServer buildServer() {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("prod-server");
        server.setStatus(1);
        return server;
    }

    private WebhookPayloadParser.GitPushEvent event(String refType, String refName) {
        return new WebhookPayloadParser.GitPushEvent(refType, refName, "alice", false);
    }

    @Test
    void invalidTokenShouldNotCreateTask() {
        when(serviceRepository.findByWebhookToken("bad-token")).thenReturn(null);

        String result = service.trigger("bad-token", event("branch", "main"));

        assertEquals("invalid token", result);
        verifyNoInteractions(taskManager);
    }

    @Test
    void disabledWebhookShouldSkip() {
        DeployService deployService = buildService();
        deployService.setWebhookEnabled(0);
        when(serviceRepository.findByWebhookToken("token")).thenReturn(deployService);

        String result = service.trigger("token", event("branch", "main"));

        assertTrue(result.contains("webhook disabled"), result);
        verifyNoInteractions(taskManager);
    }

    @Test
    void unmatchedBranchShouldSkip() {
        DeployService deployService = buildService();
        deployService.setWebhookBranch("release-*");
        when(serviceRepository.findByWebhookToken("token")).thenReturn(deployService);

        String result = service.trigger("token", event("branch", "feature-x"));

        assertTrue(result.contains("not matched"), result);
        verifyNoInteractions(taskManager);
    }

    @Test
    void branchPushShouldUseDefaultTag() {
        DeployService deployService = buildService();
        when(serviceRepository.findByWebhookToken("token")).thenReturn(deployService);
        when(serverRepository.selectById(1L)).thenReturn(buildServer());
        when(taskManager.createAutoTask(any(), eq(1L), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new DeployTask());

        String result = service.trigger("token", event("branch", "main"));

        assertTrue(result.contains("task #"), result);
        verify(taskManager).createAutoTask(eq(deployService), eq(1L), eq("prod-server"),
                eq("latest"), eq("webhook"), eq("alice@main"));
    }

    @Test
    void tagPushShouldUseTagAsDeployTag() {
        DeployService deployService = buildService();
        when(serviceRepository.findByWebhookToken("token")).thenReturn(deployService);
        when(serverRepository.selectById(1L)).thenReturn(buildServer());
        when(taskManager.createAutoTask(any(), eq(1L), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new DeployTask());

        service.trigger("token", event("tag", "v1.2.0"));

        verify(taskManager).createAutoTask(eq(deployService), eq(1L), eq("prod-server"),
                eq("v1.2.0"), eq("webhook"), eq("alice@v1.2.0"));
    }

    @Test
    void runningConflictShouldSkip() {
        DeployService deployService = buildService();
        when(serviceRepository.findByWebhookToken("token")).thenReturn(deployService);
        when(serverRepository.selectById(1L)).thenReturn(buildServer());
        when(taskManager.createAutoTask(any(), eq(1L), anyString(), anyString(), anyString(), anyString()))
                .thenReturn(null);

        String result = service.trigger("token", event("branch", "main"));

        assertTrue(result.contains("already running"), result);
    }

    @Test
    void branchMatchRuleTest() {
        // empty = match all
        assertTrue(WebhookTriggerService.branchMatched(null, "branch", "anything"));
        assertTrue(WebhookTriggerService.branchMatched("", "branch", "anything"));
        // prefix wildcard
        assertTrue(WebhookTriggerService.branchMatched("release-*", "branch", "release-1.0"));
        assertFalse(WebhookTriggerService.branchMatched("release-*", "branch", "main"));
        // exact match
        assertTrue(WebhookTriggerService.branchMatched("main", "branch", "main"));
        assertFalse(WebhookTriggerService.branchMatched("main", "branch", "master"));
    }
}
