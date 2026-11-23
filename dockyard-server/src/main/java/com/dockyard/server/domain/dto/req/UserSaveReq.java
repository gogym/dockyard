package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * User save request (create/update).
 */
@Data
public class UserSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * User ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Account cannot be empty")
    @Size(max = 64, message = "Account must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9_-]+$", message = "Account allows only letters, digits, underscore and hyphen")
    private String account;

    /**
     * Password digest (the frontend submits sha256(plaintext)). Required on create; empty on
     * update = keep the password unchanged.
     * <p>
     * Constrained to 64 hex characters: the server only ever sees the digest and cannot check
     * plaintext length, so the digest format is the only entry-point constraint.
     */
    @Pattern(regexp = "^$|^[0-9a-fA-F]{64}$", message = "Password must be a 64-character sha256 digest")
    private String password;

    @NotBlank(message = "Nickname must not be empty")
    @Size(max = 64, message = "Nickname must be at most 64 characters")
    private String nickname;

    /**
     * Role ID list.
     */
    @NotEmpty(message = "Assign at least one role")
    private List<Long> roleIds;

    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status = 1;
}
