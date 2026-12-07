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

    /**
     * Saved server id, sent by the edit drawer. It is used for one thing only: resolving the stored
     * credential when {@link #credential} is left blank (see {@link #credential}). Connection parameters
     * are never read from the record, so a test always probes what is currently on screen.
     */
    private Long id;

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
     * Credential plaintext (password or private key content). Blank means "reuse the stored credential of
     * {@link #id}", the edit drawer's "leave empty to keep the current credential" convention - the field is
     * never re-displayed there, so a mandatory credential would either block the test or push callers to
     * test the saved record instead, silently ignoring a freshly typed host/port/user. Validated in the
     * service rather than here because blank is legal only together with an id.
     */
    private String credential;
}
