package com.dockyard.server.module.server.service;

import com.dockyard.server.module.env.repository.DeployEnvRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.toolchain.repository.DeployToolchainRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.LocalServerReq;
import com.dockyard.server.domain.dto.req.ServerSaveReq;
import com.dockyard.server.domain.dto.resp.ServerDeleteCheckResp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.List;

/**
 * The built-in platform-host record (is_local=1): deletable like any standard server; name/role/remark/status
 * are editable while the SSH info stays built-in; UI add-local (host picked from detection candidates):
 * built-in placeholder defaults plus migration of services without a build machine
 */
class DeployServerManagerLocalServerTest {

    private DeployServerRepository repository;
    private DeployServiceRepository serviceRepository;
    private DeployToolchainRepository toolchainRepository;
    private DeployServerManager manager;
    private DeployServer localServer;

    @BeforeEach
    void setUp() {
        repository = mock(DeployServerRepository.class);
        serviceRepository = mock(DeployServiceRepository.class);
        DeployServerManager realManager = new DeployServerManager();
        ReflectionTestUtils.setField(realManager, "deployServerRepository", repository);
        ReflectionTestUtils.setField(realManager, "deployServiceRepository", serviceRepository);
        toolchainRepository = mock(DeployToolchainRepository.class);
        ReflectionTestUtils.setField(realManager, "deployToolchainRepository", toolchainRepository);
        ReflectionTestUtils.setField(realManager, "deployEnvRepository", mock(DeployEnvRepository.class));
        ReflectionTestUtils.setField(realManager, "credentialCipher", mock(CredentialCipher.class));
        ReflectionTestUtils.setField(realManager, "sshExecutor", mock(SshExecutor.class));
        manager = realManager;

        localServer = new DeployServer();
        localServer.setId(1L);
        localServer.setName("platform host");
        localServer.setHost("127.0.0.1");
        localServer.setSshPort(22);
        localServer.setSshUser("local");
        localServer.setRole("builder");
        localServer.setIsLocal(1);
        localServer.setStatus(1);
    }

    @Test
    void deleteLocalServerShouldDeleteNormally() {
        // The platform-host record is handled like a standard server: deletable, owning toolchains cascade-deleted,
        // dangling service references fail explicitly on next use, re-addable after re-discovery
        when(repository.selectById(1L)).thenReturn(localServer);

        manager.delete(1L);
        verify(repository).deleteById(1L);
        verify(toolchainRepository).deleteByServer(1L);
    }

    @Test
    void deleteCheckShouldCountReferencingServicesAndToolchains() {
        // Pre-delete reference check: counts services referencing it as build machine / default deploy target
        // and the owning toolchains (toolchains are deleted along with the server)
        when(repository.selectById(1L)).thenReturn(localServer);
        DeployService service = new DeployService();
        service.setName("order-service");
        when(serviceRepository.findByServerReference(1L)).thenReturn(List.of(service));
        when(toolchainRepository.countByServer(1L)).thenReturn(2L);

        ServerDeleteCheckResp resp = manager.deleteCheck(1L);

        assertEquals(1, resp.getServiceCount());
        assertEquals(List.of("order-service"), resp.getServiceNames());
        assertEquals(2, resp.getToolchainCount());
    }

    @Test
    void testSshLocalServerShouldReject() {
        when(repository.selectById(1L)).thenReturn(localServer);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> manager.testSsh(1L));
        assertTrue(ex.getMessage().contains("no connectivity test needed"));
    }

    @Test
    void loadWithCredentialLocalServerShouldReject() {
        when(repository.selectById(1L)).thenReturn(localServer);

        assertThrows(IllegalStateException.class, () -> manager.loadWithCredential(1L));
    }

    @Test
    void saveLocalServerShouldUpdateEditableFieldsOnly() {
        when(repository.selectById(1L)).thenReturn(localServer);
        when(repository.findByName("local-alias")).thenReturn(null);

        ServerSaveReq req = new ServerSaveReq();
        req.setId(1L);
        req.setName("local-alias");
        req.setHost("1.2.3.4");
        req.setSshPort(2222);
        req.setSshUser("hacker");
        req.setRole("both");
        req.setGitProxy("http://127.0.0.1:7890/");
        req.setRemark("new remark");
        req.setStatus(0);

        manager.save(req);

        // Name/role/remark/status take effect; host/SSH connection info stay built-in, credentials untouched
        assertEquals("local-alias", localServer.getName());
        assertEquals("both", localServer.getRole());
        assertEquals("new remark", localServer.getRemark());
        assertEquals(0, localServer.getStatus());
        assertEquals("127.0.0.1", localServer.getHost());
        assertEquals("local", localServer.getSshUser());
        // Proxy is editable on the built-in record (normalized: trailing slash dropped); the proxy is
        // now resolved lazily per connection, so there is no JVM-global re-apply to assert here
        assertEquals("http://127.0.0.1:7890", localServer.getGitProxy());
        verify(repository).findByName("local-alias");
        verify(repository).updateById(localServer);
    }

    @Test
    void saveLocalServerShouldRejectDuplicateName() {
        when(repository.selectById(1L)).thenReturn(localServer);
        DeployServer other = new DeployServer();
        other.setId(2L);
        when(repository.findByName("duplicate")).thenReturn(other);

        ServerSaveReq req = new ServerSaveReq();
        req.setId(1L);
        req.setName("duplicate");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> manager.save(req));
        assertTrue(ex.getMessage().contains("already exists"));
        verify(repository, never()).updateById(any(DeployServer.class));
    }

    @Test
    void loadServerShouldReturnRecordWithoutCredential() {
        when(repository.selectById(1L)).thenReturn(localServer);

        assertEquals("platform host", manager.loadServer(1L).getName());
    }

    @Test
    void isBuildableShouldRespectLocalAndStatus() {
        when(repository.selectById(1L)).thenReturn(localServer);
        // Local and remote share the same rule: buildable only when role is builder/both and enabled
        assertTrue(manager.isBuildable(1L));

        localServer.setRole("target");
        assertFalse(manager.isBuildable(1L));
        localServer.setRole("builder");

        localServer.setStatus(0);
        assertFalse(manager.isBuildable(1L));
        localServer.setStatus(1);

        // Remote build-machine semantics unchanged
        DeployServer remote = new DeployServer();
        remote.setId(2L);
        remote.setRole("builder");
        remote.setStatus(1);
        when(repository.selectById(2L)).thenReturn(remote);
        assertTrue(manager.isBuildable(2L));

        DeployServer targetOnly = new DeployServer();
        targetOnly.setId(3L);
        targetOnly.setRole("target");
        targetOnly.setStatus(1);
        when(repository.selectById(3L)).thenReturn(targetOnly);
        assertFalse(manager.isBuildable(3L));
    }

    @Test
    void isTargetableShouldRespectRoleAndStatus() {
        // Same rule as isBuildable: exists-and-enabled plus role check; a build-only machine
        // (the default for a UI-added platform host) cannot serve as a deploy target
        when(repository.selectById(1L)).thenReturn(localServer);
        assertFalse(manager.isTargetable(1L));

        localServer.setRole("both");
        assertTrue(manager.isTargetable(1L));
        localServer.setRole("target");
        assertTrue(manager.isTargetable(1L));
        // Legacy rows without a role: normalized to target, so existing deploy targets are not
        // wrongly judged unusable
        localServer.setRole(null);
        assertTrue(manager.isTargetable(1L));

        localServer.setRole("target");
        localServer.setStatus(0);
        assertFalse(manager.isTargetable(1L));
        localServer.setStatus(1);

        assertFalse(manager.isTargetable(null));
        assertFalse(manager.isTargetable(999L));
    }

    @Test
    void isLocalShouldMatchBuiltInRecordOnly() {
        when(repository.selectById(1L)).thenReturn(localServer);

        DeployServer remote = new DeployServer();
        remote.setId(2L);
        remote.setRole("builder");
        remote.setIsLocal(0);
        when(repository.selectById(2L)).thenReturn(remote);

        assertTrue(manager.isLocal(1L));
        assertFalse(manager.isLocal(2L));
        assertFalse(manager.isLocal(null));
        assertFalse(manager.isLocal(999L));
    }

    @Test
    void findLocalShouldQueryByIsLocalFlag() {
        when(repository.selectOne(any())).thenReturn(localServer);

        assertEquals(1L, manager.findLocal().getId());
        Mockito.verify(repository).selectOne(any());
    }

    @Test
    void addLocalShouldCreateWithBuiltInPlaceholdersAndMigrate() {
        when(repository.selectOne(any())).thenReturn(null);
        when(repository.findByName("platform host")).thenReturn(null);
        doAnswer(inv -> {
            DeployServer s = inv.getArgument(0);
            s.setId(100L);
            return 1;
        }).when(repository).insert(any(DeployServer.class));

        LocalServerReq req = new LocalServerReq();
        req.setName("platform host");
        req.setHost("192.168.1.10");

        manager.addLocal(req);

        // SSH connection info/credential are built-in placeholders; role/status default to
        // builder/enabled; remark carries probe info
        org.mockito.ArgumentCaptor<DeployServer> captor = org.mockito.ArgumentCaptor.forClass(DeployServer.class);
        verify(repository).insert(captor.capture());
        DeployServer created = captor.getValue();
        assertEquals("platform host", created.getName());
        assertEquals("192.168.1.10", created.getHost());
        assertEquals(1, created.getIsLocal());
        assertEquals(22, created.getSshPort());
        assertEquals("local", created.getSshUser());
        assertEquals("password", created.getAuthType());
        assertEquals("", created.getCredential());
        assertEquals("builder", created.getRole());
        assertEquals(1, created.getStatus());
        assertTrue(created.getRemark().contains("Auto-detected: "));
        // Services without a build machine are explicitly pointed at the local host (idempotent migration)
        verify(serviceRepository).updateNullBuildServerToLocal(100L);
    }

    @Test
    void addLocalShouldRejectWhenLocalExists() {
        when(repository.selectOne(any())).thenReturn(localServer);

        LocalServerReq req = new LocalServerReq();
        req.setName("platform host");
        req.setHost("127.0.0.1");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> manager.addLocal(req));
        assertTrue(ex.getMessage().contains("already exists and cannot be added again"));
        verify(repository, never()).insert(any(DeployServer.class));
    }

    @Test
    void addLocalShouldRejectDuplicateName() {
        when(repository.selectOne(any())).thenReturn(null);
        DeployServer other = new DeployServer();
        other.setId(2L);
        when(repository.findByName("duplicate")).thenReturn(other);

        LocalServerReq req = new LocalServerReq();
        req.setName("duplicate");
        req.setHost("127.0.0.1");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class, () -> manager.addLocal(req));
        assertTrue(ex.getMessage().contains("already exists"));
        verify(repository, never()).insert(any(DeployServer.class));
    }
}
