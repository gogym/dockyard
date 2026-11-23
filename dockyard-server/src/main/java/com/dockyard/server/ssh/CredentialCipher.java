package com.dockyard.server.ssh;

import com.dockyard.server.config.JenkinsProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermission;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/**
 * AES-GCM encryption/decryption for SSH credentials.
 * <p>
 * Master key resolution priority: config property dockyard.jenkins.cred-key → environment
 * variable DOCKYARD_JENKINS_CRED_KEY → auto-generated and persisted to ~/.dockyard/cred.key
 * (zero manual configuration).
 */
@Slf4j
@Component
public class CredentialCipher {

    private static final String ALGORITHM = "AES/GCM/NoPadding";
    private static final int GCM_TAG_BITS = 128;
    private static final int IV_BYTES = 12;
    /** Cipher format marker prefix, allows future algorithm rotation */
    private static final String PREFIX = "enc1:";
    /** Mask for ordinary passwords */
    private static final String MASK_ALL = "******";
    /** Mask for private keys: only the type line is echoed */
    private static final String MASK_KEY_SUFFIX = "...(private key)";

    private final SecretKeySpec keySpec;
    private final SecureRandom random = new SecureRandom();

    public CredentialCipher(JenkinsProperties properties) {
        this.keySpec = new SecretKeySpec(resolveMasterKey(properties), "AES");
    }

    /**
     * Encrypts plain credentials and returns enc1:base64(iv + cipher).
     */
    public String encrypt(String plainText) {
        try {
            byte[] iv = new byte[IV_BYTES];
            random.nextBytes(iv);
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.ENCRYPT_MODE, keySpec, new GCMParameterSpec(GCM_TAG_BITS, iv));
            byte[] encrypted = cipher.doFinal(plainText.getBytes(StandardCharsets.UTF_8));
            byte[] combined = new byte[iv.length + encrypted.length];
            System.arraycopy(iv, 0, combined, 0, iv.length);
            System.arraycopy(encrypted, 0, combined, iv.length, encrypted.length);
            return PREFIX + Base64.getEncoder().encodeToString(combined);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to encrypt credentials", e);
        }
    }

    /**
     * Decrypts cipher text; returns null on failure (no exception, so decryption problems never
     * block query paths).
     */
    public String decrypt(String cipherText) {
        if (cipherText == null || !cipherText.startsWith(PREFIX)) {
            return null;
        }
        try {
            byte[] combined = Base64.getDecoder().decode(cipherText.substring(PREFIX.length()));
            Cipher cipher = Cipher.getInstance(ALGORITHM);
            cipher.init(Cipher.DECRYPT_MODE, keySpec,
                    new GCMParameterSpec(GCM_TAG_BITS, combined, 0, IV_BYTES));
            byte[] plain = cipher.doFinal(combined, IV_BYTES, combined.length - IV_BYTES);
            return new String(plain, StandardCharsets.UTF_8);
        } catch (Exception e) {
            log.error("Failed to decrypt credentials (the master key may have changed)", e);
            return null;
        }
    }

    /**
     * Builds the credential mask (never contains plain text).
     */
    public String mask(String cipherText) {
        String plain = decrypt(cipherText);
        if (plain == null) {
            return MASK_ALL;
        }
        if (plain.contains("\n")) {
            // Private key: show the type line (threshold 60 keeps -----BEGIN OPENSSH PRIVATE KEY----- fully visible)
            String firstLine = plain.split("\n")[0].trim();
            return firstLine.length() > 60 ? firstLine.substring(0, 60) + MASK_KEY_SUFFIX : firstLine + MASK_KEY_SUFFIX;
        }
        return MASK_ALL;
    }

    /**
     * Whether the value is merely the echo mask. OpenAPI callers tend to submit confidential
     * fields of a query result back as-is, and the mask is not the plain credential - encrypting
     * it into the database would permanently lose the real credential, surfacing as an
     * unexplained deployment connection failure afterwards.
     */
    public static boolean isMasked(String value) {
        return value != null && (value.contains(MASK_ALL) || value.endsWith(MASK_KEY_SUFFIX));
    }

    /**
     * Master key: config property → environment variable → locally auto-generated file.
     */
    private byte[] resolveMasterKey(JenkinsProperties properties) {
        String masterKey = properties.getCredKey();
        if (masterKey == null || masterKey.isBlank()) {
            masterKey = System.getenv("DOCKYARD_JENKINS_CRED_KEY");
        }
        if (masterKey == null || masterKey.isBlank()) {
            masterKey = loadOrCreateKeyFile();
            log.info("No credential master key configured; generated a local key at ~/.dockyard/cred.key");
        }
        try {
            // SHA-256 normalizes any input into a 256-bit AES key
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(masterKey.getBytes(StandardCharsets.UTF_8));
            return digest;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to initialize the credential master key", e);
        }
    }

    private String loadOrCreateKeyFile() {
        try {
            Path dir = Path.of(System.getProperty("user.home"), ".dockyard");
            Files.createDirectories(dir);
            Path keyFile = dir.resolve("cred.key");
            if (Files.exists(keyFile)) {
                String key = Files.readString(keyFile).trim();
                if (!key.isEmpty()) {
                    return key;
                }
            }
            byte[] bytes = new byte[32];
            random.nextBytes(bytes);
            String key = Base64.getEncoder().encodeToString(bytes);
            Files.writeString(keyFile, key);
            // Best-effort file permission tightening (effective on POSIX; ignored on Windows)
            try {
                Files.setPosixFilePermissions(keyFile, Set.of(
                        PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE));
            } catch (UnsupportedOperationException ignored) {
                // Non-POSIX file system
            }
            return key;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to read/write the credential key file: ~/.dockyard/cred.key", e);
        }
    }
}
