package com.dockyard.server.module.credential.service;

import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.module.credential.repository.DeployCredentialRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.entity.DeployCredential;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.CredentialSaveReq;
import com.dockyard.server.domain.dto.resp.CredentialResp;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Credential-center tests: encrypted storage / editing keeps the old cipher / referenced credentials
 * refuse deletion / resolve by name
 */
@ExtendWith(MockitoExtension.class)
class CredentialManagerTest {

    @Mock
    private DeployCredentialRepository credentialRepository;
    @Mock
    private DeployServiceRepository serviceRepository;

    private CredentialCipher cipher;
    private CredentialManager manager;

    @BeforeEach
    void setUp() {
        JenkinsProperties properties = new JenkinsProperties();
        properties.setCredKey("unit-test-master-key");
        cipher = new CredentialCipher(properties);
        manager = new CredentialManager(credentialRepository, serviceRepository, cipher);
    }

    private CredentialSaveReq buildReq(String name, String type, String secret) {
        CredentialSaveReq req = new CredentialSaveReq();
        req.setName(name);
        req.setType(type);
        req.setUsername("registry".equals(type) || "username_password".equals(type) ? "deploy-user" : null);
        req.setSecret(secret);
        req.setStatus(1);
        return req;
    }

    @Test
    void createShouldEncryptSecretBeforeInsert() {
        when(credentialRepository.findByName("git-token")).thenReturn(null);

        manager.save(buildReq("git-token", "git_token", "ghp_plain_secret"));

        ArgumentCaptor<DeployCredential> captor = ArgumentCaptor.forClass(DeployCredential.class);
        verify(credentialRepository).insert(captor.capture());
        assertTrue(captor.getValue().getSecret().startsWith("enc1:"), "the stored value must be ciphertext");
        assertEquals("ghp_plain_secret", cipher.decrypt(captor.getValue().getSecret()));
    }

    @Test
    void duplicateNameShouldBeRejected() {
        when(credentialRepository.findByName("git-token")).thenReturn(new DeployCredential());

        assertThrows(IllegalArgumentException.class,
                () -> manager.save(buildReq("git-token", "git_token", "secret")));
        verify(credentialRepository, never()).insert(any(DeployCredential.class));
    }

    @Test
    void createWithoutSecretShouldBeRejected() {
        CredentialSaveReq req = buildReq("git-token", "git_token", null);

        assertThrows(IllegalArgumentException.class, () -> manager.save(req));
    }

    @Test
    void editWithBlankSecretShouldKeepOldCipher() {
        DeployCredential existing = new DeployCredential();
        existing.setId(5L);
        existing.setName("git-token");
        existing.setSecret(cipher.encrypt("old-secret"));
        when(credentialRepository.selectById(5L)).thenReturn(existing);
        lenient().when(credentialRepository.findByName("git-token")).thenReturn(existing);

        CredentialSaveReq req = buildReq("git-token", "git_token", "");
        req.setId(5L);
        CredentialResp resp = manager.save(req);

        verify(credentialRepository, never()).insert(any(DeployCredential.class));
        assertEquals("old-secret", cipher.decrypt(existing.getSecret()), "a blank secret keeps the original ciphertext");
    }

    @Test
    void deleteReferencedCredentialShouldBeRejected() {
        DeployCredential credential = new DeployCredential();
        credential.setId(5L);
        credential.setName("git-token");
        when(credentialRepository.selectById(5L)).thenReturn(credential);
        DeployService referencing = new DeployService();
        referencing.setName("dockyard-server");
        when(serviceRepository.selectList(any())).thenReturn(List.of(referencing));

        IllegalStateException e = assertThrows(IllegalStateException.class, () -> manager.delete(5L));
        assertTrue(e.getMessage().contains("dockyard-server"), e.getMessage());
        verify(credentialRepository, never()).deleteById(any(java.io.Serializable.class));
    }

    @Test
    void resolveShouldDecryptAndReturnUsername() {
        DeployCredential credential = new DeployCredential();
        credential.setId(5L);
        credential.setName("tcr-cred");
        credential.setType("registry");
        credential.setUsername("deploy-user");
        credential.setSecret(cipher.encrypt("P@ssw0rd"));
        credential.setStatus(1);
        when(credentialRepository.findByName("tcr-cred")).thenReturn(credential);

        CredentialManager.CredentialValue value = manager.resolve("tcr-cred");

        assertEquals("deploy-user", value.username());
        assertEquals("P@ssw0rd", value.secret());
    }

    @Test
    void resolveDisabledCredentialShouldBeRejected() {
        DeployCredential credential = new DeployCredential();
        credential.setName("tcr-cred");
        credential.setSecret(cipher.encrypt("x"));
        credential.setStatus(0);
        when(credentialRepository.findByName("tcr-cred")).thenReturn(credential);

        assertThrows(IllegalArgumentException.class, () -> manager.resolve("tcr-cred"));
    }

    @Test
    void resolveUnknownCredentialShouldBeRejected() {
        when(credentialRepository.findByName("nope")).thenReturn(null);

        assertThrows(IllegalArgumentException.class, () -> manager.resolve("nope"));
    }

    @Test
    void registryTypeWithoutUsernameShouldFailValidation() {
        CredentialSaveReq req = buildReq("tcr-cred", "registry", "secret");
        req.setUsername(null);

        assertThrows(IllegalArgumentException.class, () -> manager.save(req));
    }
}
