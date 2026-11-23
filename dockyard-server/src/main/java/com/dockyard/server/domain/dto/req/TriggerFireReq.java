package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Manual deploy trigger request.
 */
@Data
public class TriggerFireReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Service ID.
     */
    @NotNull(message = "Service ID must not be empty")
    private Long serviceId;

    /**
     * Deploy image tag (empty = use the service default tag).
     */
    @Size(max = 64, message = "Version tag must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "Version tag allows only letters, digits, dot, underscore, hyphen")
    private String deployTag;
}
