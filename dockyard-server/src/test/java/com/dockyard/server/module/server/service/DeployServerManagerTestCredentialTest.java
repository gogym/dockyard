package com.dockyard.server.module.server.service;

import com.dockyard.server.domain.dto.req.ServerTestReq;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.SshExecutor;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.test.util.ReflectionTestUtils;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Credential fallback for the parameter-based SSH test: the edit drawer never re-displays the credential,
 * so "blank" must reuse the stored secret while host/port/user/authType stay exactly as typed. The old front
 * end responded to a blank field by testing the saved record by ID, which silently ignored every connection
 * edit - the reported case was a changed username tested against the previous one
 */
class DeployServerManagerTestCredentialTest {

    private DeployServerRepository repository;
    private CredentialCipher credentialCipher;
    private SshExecutor sshExecutor;
    private DeployServerManager manager;
    private DeployServer saved;

    @BeforeEach
    void setUp() {
        repository = mock(DeployServerRepository.class);
        credentialCipher = mock(CredentialCipher.class);
        sshExecutor = mock(SshExecutor.class);
        DeployServerManager real = new DeployServerManager();
        ReflectionTestUtils.setField(real, "deployServerRepository", repository);
        ReflectionTestUtils.setField(real, "credentialCipher", credentialCipher);
        ReflectionTestUtils.setField(real, "sshExecutor", sshExecutor);
        manager = real;

        saved = new DeployServer();
        saved.setId(7L);
        saved.setHost("10.0.0.1");
        saved.setSshPort(22);
        saved.setSshUser("deploy");
        saved.setAuthType("password");
        saved.setCredential("ciphertext");
        when(repository.selectById(7L)).thenReturn(saved);
        when(credentialCipher.decrypt("ciphertext")).thenReturn("stored-secret");
        when(sshExecutor.testConnection(any(DeployServer.class), anyString())).thenReturn(true);
    }

    /** Edit drawer state: connection fields retyped, credential left empty */
    private static ServerTestReq editReq() {
        ServerTestReq req = new ServerTestReq();
        req.setId(7L);
        req.setHost("159.75.158.97");
        req.setSshPort(2222);
        req.setSshUser("root");
        req.setAuthType("password");
        req.setCredential("");
        return req;
    }

    @Test
    void blankCredentialReusesTheStoredSecretButKeepsTheTypedConnectionParams() {
        assertTrue(manager.testSshByParams(editReq()));

        ArgumentCaptor<DeployServer> probed = ArgumentCaptor.forClass(DeployServer.class);
        ArgumentCaptor<String> secret = ArgumentCaptor.forClass(String.class);
        verify(sshExecutor).testConnection(probed.capture(), secret.capture());
        assertEquals("159.75.158.97", probed.getValue().getHost());
        assertEquals(2222, probed.getValue().getSshPort());
        assertEquals("root", probed.getValue().getSshUser());
        assertEquals("stored-secret", secret.getValue());
    }

    /** With a credential typed in, nothing is read from the record: the test is pure parameters */
    @Test
    void typedCredentialDoesNotTouchTheSavedRecord() {
        ServerTestReq req = editReq();
        req.setCredential("fresh-secret");

        manager.testSshByParams(req);

        verify(repository, never()).selectById(any());
        verify(sshExecutor).testConnection(any(DeployServer.class), eq("fresh-secret"));
    }

    /** The masked echo means "unchanged" in save() too; the test must read it the same way */
    @Test
    void maskedCredentialCountsAsUnchanged() {
        ServerTestReq req = editReq();
        req.setCredential("******");

        manager.testSshByParams(req);

        verify(sshExecutor).testConnection(any(DeployServer.class), eq("stored-secret"));
    }

    /** Add drawer: no id to fall back to, so an empty credential stays a validation error */
    @Test
    void blankCredentialWithoutIdIsRejected() {
        ServerTestReq req = editReq();
        req.setId(null);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> manager.testSshByParams(req));
        assertTrue(ex.getMessage().contains("Credential must not be empty"), ex.getMessage());
    }

    /** Password -> private key with an empty field would test a key that was never entered */
    @Test
    void authTypeChangeRequiresANewCredential() {
        ServerTestReq req = editReq();
        req.setAuthType("private_key");

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> manager.testSshByParams(req));
        assertTrue(ex.getMessage().contains("Auth type changed from password to private_key"), ex.getMessage());
        verify(sshExecutor, never()).testConnection(any(DeployServer.class), anyString());
    }

    /** The built-in platform-host record carries placeholder credentials and is never reached over SSH */
    @Test
    void platformHostIsRejected() {
        saved.setIsLocal(1);

        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> manager.testSshByParams(editReq()));
        assertTrue(ex.getMessage().contains("no connectivity test needed"), ex.getMessage());
    }

    /** A ciphertext the master key no longer opens must be reported, not sent to the daemon as null */
    @Test
    void undecryptableStoredCredentialAsksForReentry() {
        when(credentialCipher.decrypt("ciphertext")).thenReturn(null);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> manager.testSshByParams(editReq()));
        assertTrue(ex.getMessage().contains("re-enter the credential"), ex.getMessage());
    }
}
