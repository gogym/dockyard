package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Platform local machine record creation request (the "platform local" type in the create
 * drawer; host is picked from detection candidates).
 */
@Data
public class LocalServerReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotBlank(message = "Server name must not be empty")
    @Size(max = 64, message = "Server name must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._\\-\u4e00-\u9fa5]+$",
            message = "Server name allows only Chinese/English letters, digits, dot, underscore and hyphen")
    private String name;

    /**
     * Local address: detected intranet IPv4, 127.0.0.1, or hostname (picked from candidates
     * or typed by the user).
     */
    @NotBlank(message = "Local address must not be empty")
    @Size(max = 128, message = "Local address must be at most 128 characters")
    private String host;

    /**
     * Role: target (deploy only), builder (build only), both (default builder).
     */
    @Pattern(regexp = "^(target|builder|both)?$", message = "Role supports only target, builder, both")
    private String role;

    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Owning environment (null = not managed in the environment dimension); once owned,
     * releases are constrained by the promotion chain / release window / freeze period.
     */
    private Long envId;

    /**
     * Status: 1-enabled, 0-disabled (default enabled).
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;
}
