package com.dockyard.server.ssh;

import com.dockyard.server.config.JenkinsProperties;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * AES-GCM credential encryption/decryption tests (fixed test master key; the local key file is
 * never touched).
 */
class CredentialCipherTest {

    private static final String MASTER_KEY = "unit-test-master-key-0123456789abcdef";

    private CredentialCipher cipher;

    @BeforeEach
    void setUp() {
        JenkinsProperties properties = new JenkinsProperties();
        properties.setCredKey(MASTER_KEY);
        cipher = new CredentialCipher(properties);
    }

    @Test
    void encryptDecryptRoundTrip() {
        String credential = "P@ssw0rd-pässwörd-123";
        String encrypted = cipher.encrypt(credential);
        assertTrue(encrypted.startsWith("enc1:"), "cipher text must carry the enc1: prefix");
        assertNotEquals(credential, encrypted);
        assertEquals(credential, cipher.decrypt(encrypted));
    }

    @Test
    void encryptShouldProduceDifferentCiphertextEachTime() {
        // AES-GCM random IV: encrypting the same plain text twice yields different cipher texts
        String encrypted1 = cipher.encrypt("same-plain");
        String encrypted2 = cipher.encrypt("same-plain");
        assertNotEquals(encrypted1, encrypted2);
        assertEquals("same-plain", cipher.decrypt(encrypted1));
        assertEquals("same-plain", cipher.decrypt(encrypted2));
    }

    @Test
    void decryptShouldReturnNullForGarbageInput() {
        assertNull(cipher.decrypt(null));
        assertNull(cipher.decrypt(""));
        assertNull(cipher.decrypt("not-encrypted-plain-text"));
        assertNull(cipher.decrypt("enc1:not-valid-base64!!!"));
        // Cipher text encrypted with a wrong key returns null instead of throwing
        assertNull(cipher.decrypt("enc1:AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA"));
    }

    @Test
    void crossKeyDecryptionShouldFailGracefully() {
        JenkinsProperties otherProps = new JenkinsProperties();
        otherProps.setCredKey("another-master-key");
        CredentialCipher otherCipher = new CredentialCipher(otherProps);

        String encrypted = cipher.encrypt("secret");
        assertNull(otherCipher.decrypt(encrypted), "decryption after a key change should return null (no exception)");
    }

    @Test
    void maskShouldHidePasswordAndShowPrivateKeyType() {
        // Password: always masked
        String passwordMask = cipher.mask(cipher.encrypt("my-password"));
        assertEquals("******", passwordMask);

        // Private key: the type line is shown
        String privateKey = "-----BEGIN OPENSSH PRIVATE KEY-----\nabc\ndef\n-----END OPENSSH PRIVATE KEY-----";
        String keyMask = cipher.mask(cipher.encrypt(privateKey));
        assertTrue(keyMask.startsWith("-----BEGIN OPENSSH PRIVATE KEY-----"), keyMask);
        assertTrue(keyMask.endsWith("(private key)"), keyMask);

        // Undecryptable cipher text: fallback mask
        assertEquals("******", cipher.mask("enc1:broken"));
    }
}
