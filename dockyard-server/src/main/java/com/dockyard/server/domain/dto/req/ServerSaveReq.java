package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Server save request (create/update).
 */
@Data
public class ServerSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Server name must not be empty")
    @Size(max = 64, message = "Server name must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._\\-\u4e00-\u9fa5]+$", message = "Server name allows only Chinese/English letters, digits, dot, underscore and hyphen")
    private String name;

    @NotBlank(message = "Server address must not be empty")
    @Size(max = 128, message = "Server address must be at most 128 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._\\-:]+$", message = "Server address allows only letters, digits, dot, underscore and hyphen (hostname or IP)")
    private String host;

    @Min(value = 1, message = "Invalid SSH port")
    @Max(value = 65535, message = "Invalid SSH port")
    private Integer sshPort = 22;

    @NotBlank(message = "SSH username must not be empty")
    @Size(max = 64, message = "SSH username must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._\\-@]+$", message = "SSH username allows only letters, digits, dot, underscore, hyphen and @")
    private String sshUser;

    /**
     * Auth type: password / private_key.
     */
    @NotBlank(message = "Auth type must not be empty")
    @Pattern(regexp = "^(password|private_key)$", message = "Auth type supports only password or private_key")
    private String authType;

    /**
     * Owning environment ID (empty = not managed in the environment dimension; build
     * machines may be environment-less).
     */
    private Long envId;

    /**
     * Credential plaintext (password or private key content). Empty on update = keep the
     * credential unchanged.
     */
    @Size(max = 3000, message = "Credential content must be at most 3000 characters (the encrypted form must fit a 4096 column; for overlong private keys use the credential store)")
    private String credential;

    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Role: target (deploy only), builder (build only), both (empty = target, for backward
     * compatibility with old data).
     */
    @Pattern(regexp = "^(target|builder|both)?$", message = "Role supports only target, builder, both")
    private String role;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status = 1;
}
