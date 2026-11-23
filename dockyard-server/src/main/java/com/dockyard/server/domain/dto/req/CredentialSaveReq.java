package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Credential save request (create/update; on update an empty secret = keep the existing
 * ciphertext).
 */
@Data
public class CredentialSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Credential ID (required on update).
     */
    private Long id;

    /**
     * Credential name (unique).
     */
    @Size(max = 64, message = "Credential name must be at most 64 characters")
    @Pattern(regexp = "^[A-Za-z0-9._\\-\\u4e00-\\u9fa5]+$", message = "Credential name allows only Chinese/English letters, digits, dot, underscore and hyphen")
    private String name;

    /**
     * Type: git_token / registry / username_password / secret.
     */
    @Pattern(regexp = "^(git_token|registry|username_password|secret)$",
            message = "Credential type supports only git_token/registry/username_password/secret")
    private String type;

    /**
     * Username (used by registry/username_password types).
     */
    @Size(max = 128, message = "Username must be at most 128 characters")
    private String username;

    /**
     * Secret plaintext (required on create; leave empty on update = unchanged).
     * <p>
     * The limit is derived from the ciphertext landing in a TEXT column: plaintext is never
     * silently truncated no matter how long; for longer secrets, store them via other channels.
     */
    @Size(max = 4096, message = "Secret must be at most 4096 characters")
    private String secret;

    /**
     * Remark.
     */
    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;

    /**
     * Type whitelist.
     */
    public static final java.util.Set<String> TYPES = java.util.Set.of(
            "git_token", "registry", "username_password", "secret");

    /**
     * Validates the request's legality.
     */
    public void validate() {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Credential name must not be empty");
        }
        if (name.length() > 64) {
            throw new IllegalArgumentException("Credential name must be at most 64 characters");
        }
        if (!name.matches("^[A-Za-z0-9._\\-\\u4e00-\\u9fa5]+$")) {
            throw new IllegalArgumentException("Credential name allows only Chinese/English letters, digits, dot, underscore and hyphen");
        }
        if (type == null || !TYPES.contains(type)) {
            throw new IllegalArgumentException("Invalid credential type: " + type + ", only " + TYPES + " are supported");
        }
        if (("registry".equals(type) || "username_password".equals(type))
                && (username == null || username.isBlank())) {
            throw new IllegalArgumentException("This credential type requires a username");
        }
        if (username != null && username.length() > 128) {
            throw new IllegalArgumentException("Username must be at most 128 characters");
        }
        if (status != null && (status < 0 || status > 1)) {
            throw new IllegalArgumentException("Invalid status");
        }
    }
}
