package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Role save request (create/update).
 */
@Data
public class RoleSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Role ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Role code must not be empty")
    @Size(max = 64, message = "Role code must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9_-]+$", message = "Role code allows only letters, digits, underscore and hyphen")
    private String code;

    @NotBlank(message = "Role name must not be empty")
    @Size(max = 64, message = "Role name must be at most 64 characters")
    private String name;

    /**
     * Permission point list; containing '*' means all permissions.
     */
    private List<String> permissions;

    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status = 1;
}
