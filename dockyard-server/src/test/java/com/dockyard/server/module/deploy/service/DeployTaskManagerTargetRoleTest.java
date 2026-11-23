package com.dockyard.server.module.deploy.service;

import com.dockyard.server.module.deploy.repository.DeployTaskRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.DeployTaskCreateReq;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Target-server purpose guard at the deploy-task creation entry: a "build-only" machine (e.g. the default
 * built-in platform-host record) must not receive deploy tasks. The deploy-target dropdown in the UI already
 * filters by purpose; this blocks the paths that bypass the UI (Webhook/scheduled/API) — otherwise the service
 * lands on a machine with no directory or compose conventions, with failure points buried inside steps
 */
@ExtendWith(MockitoExtension.class)
class DeployTaskManagerTargetRoleTest {

    @Mock
    private DeployServerManager serverManager;

    @Mock
    private DeployTaskRepository taskRepository;

    @InjectMocks
    private DeployTaskManager manager;

    private static DeployServer server(String role, int status) {
        DeployServer server = new DeployServer();
        server.setId(1L);
        server.setName("platform host");
        server.setHost("127.0.0.1");
        server.setRole(role);
        server.setStatus(status);
        server.setIsLocal(1);
        return server;
    }

    @Test
    void createTasksShouldRejectBuildOnlyServer() {
        // The platform-host record's purpose is build-only: the local branch skips credential loading, but the purpose guard must still block it
        when(serverManager.isLocal(1L)).thenReturn(true);
        when(serverManager.loadServer(1L)).thenReturn(server("builder", 1));
        when(serverManager.isTargetable(1L)).thenReturn(false);

        DeployTaskCreateReq req = new DeployTaskCreateReq();
        req.setServerId(1L);
        req.setServiceIds(List.of(10L));

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> manager.createTasks(req));

        assertTrue(ex.getMessage().contains("platform host"), ex.getMessage());
        assertTrue(ex.getMessage().contains("not usable as a deploy target"), ex.getMessage());
        assertTrue(ex.getMessage().contains("Server Management"), ex.getMessage());
        verify(taskRepository, never()).insert(any(DeployTask.class));
    }

    @Test
    void createAutoTaskShouldSkipBuildOnlyServer() {
        // Auto triggers skip instead of throwing (webhook/cron have no one to interact with) and must not leave any task row
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("gateway");
        when(serverManager.isTargetable(1L)).thenReturn(false);

        DeployTask task = manager.createAutoTask(service, 1L, "platform host", "latest", "webhook", "gitee");

        assertNull(task);
        verify(taskRepository, never()).insert(any(DeployTask.class));
    }

    @Test
    void requireTargetServerShouldAcceptBothRole() {
        when(serverManager.isLocal(1L)).thenReturn(true);
        when(serverManager.loadServer(1L)).thenReturn(server("both", 1));
        when(serverManager.isTargetable(1L)).thenReturn(true);

        DeployServerManager.ServerWithCredential sw = ReflectionTestUtils.invokeMethod(
                manager, "requireTargetServer", 1L);

        assertNotNull(sw);
        assertEquals("platform host", sw.server().getName());
    }
}
