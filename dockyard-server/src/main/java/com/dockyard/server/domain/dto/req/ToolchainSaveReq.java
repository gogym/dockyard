package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Build toolchain save request (create/update).
 */
@Data
public class ToolchainSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Toolchain ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Toolchain name must not be empty")
    @Size(max = 64, message = "Toolchain name must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._\\-\u4e00-\u9fa5]+$", message = "Toolchain name allows only Chinese/English letters, digits, dot, underscore and hyphen")
    private String name;

    /**
     * Type: jdk / maven / node / gradle.
     */
    @NotBlank(message = "Toolchain type must not be empty")
    @Pattern(regexp = "^(jdk|maven|node|gradle)$", message = "Toolchain type supports only jdk/maven/node/gradle")
    private String type;

    /**
     * Owning build machine server ID (empty = platform local machine).
     */
    private Long serverId;

    /**
     * Installation home directory (absolute path on the host machine, e.g. /opt/jdk-21).
     */
    @NotBlank(message = "Installation home directory must not be empty")
    @Size(max = 255, message = "Installation home directory must be at most 255 characters")
    private String homePath;

    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    private Integer status = 1;
}
