package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * SSH connectivity test request (tests directly with the given parameters; no need to save
 * the server first).
 */
@Data
public class ServerTestReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "Server address must not be empty")
    @Size(max = 128, message = "Server address must be at most 128 characters")
    private String host;

    @Min(value = 1, message = "Invalid SSH port")
    @Max(value = 65535, message = "Invalid SSH port")
    private Integer sshPort = 22;

    @NotBlank(message = "SSH username must not be empty")
    @Size(max = 64, message = "SSH username must be at most 64 characters")
    private String sshUser;

    /**
     * Auth type: password / private_key.
     */
    @NotBlank(message = "Auth type must not be empty")
    @Pattern(regexp = "^(password|private_key)$", message = "Auth type supports only password or private_key")
    private String authType;

    /**
     * Credential plaintext (password or private key content).
     */
    @NotBlank(message = "Credential must not be empty")
    private String credential;
}
