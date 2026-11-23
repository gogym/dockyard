package com.dockyard.server.domain.dto.req;

import lombok.Data;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.io.Serializable;

/**
 * Repo diff request: view changes between two commits/branches/tags.
 */
@Data
public class RepoDiffReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Service must not be empty")
    private Long serviceId;

    /**
     * Baseline commit (old).
     */
    @NotBlank(message = "Baseline commit must not be empty")
    @Size(max = 200, message = "Commit reference is too long")
    private String from;

    /**
     * Target commit (new).
     */
    @NotBlank(message = "Target commit must not be empty")
    @Size(max = 200, message = "Commit reference is too long")
    private String to;
}
