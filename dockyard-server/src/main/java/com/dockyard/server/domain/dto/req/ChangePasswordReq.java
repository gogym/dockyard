package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.io.Serializable;

/**
 * Personal password change request (self-service for the currently logged-in user; the old
 * password is verified).
 */
@Data
public class ChangePasswordReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Old password digest (the frontend submits sha256(plaintext)).
     */
    @NotBlank(message = "Old password must not be empty")
    @Pattern(regexp = "^[0-9a-fA-F]{64}$", message = "Old password must be a 64-character sha256 digest")
    private String oldPassword;

    /**
     * New password digest (the frontend submits sha256(plaintext)).
     */
    @NotBlank(message = "New password must not be empty")
    @Pattern(regexp = "^[0-9a-fA-F]{64}$", message = "New password must be a 64-character sha256 digest")
    private String newPassword;
}
