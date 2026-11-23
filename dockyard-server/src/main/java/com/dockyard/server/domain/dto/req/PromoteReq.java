package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Cross-environment promotion request: deploys to the target environment using the source
 * environment's latest successful version (or a specified tag).
 */
@Data
public class PromoteReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Service ID must not be empty")
    private Long serviceId;

    @NotNull(message = "Source environment must not be empty")
    private Long fromEnvId;

    @NotNull(message = "Target environment must not be empty")
    private Long toEnvId;

    /**
     * Specified version tag (empty = use the source environment's latest successful deploy version).
     */
    @Size(max = 64, message = "Version tag must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "Version tag allows only letters, digits, dot, underscore, hyphen")
    private String deployTag;
}
