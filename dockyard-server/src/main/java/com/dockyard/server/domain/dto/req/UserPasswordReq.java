package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import lombok.Data;

import java.io.Serializable;

/**
 * User password reset request (admin operation).
 */
@Data
public class UserPasswordReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "User ID must not be empty")
    private Long id;

    /**
     * New password digest (the frontend submits sha256(plaintext)).
     */
    @NotBlank(message = "New password must not be empty")
    @Pattern(regexp = "^[0-9a-fA-F]{64}$", message = "New password must be a 64-character sha256 digest")
    private String password;
}
