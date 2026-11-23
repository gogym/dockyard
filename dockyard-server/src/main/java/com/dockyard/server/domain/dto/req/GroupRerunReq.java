package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Orchestration group failed-service rerun request.
 */
@Data
public class GroupRerunReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Release run ID.
     */
    @NotNull(message = "Release run ID must not be empty")
    private Long runId;

    /**
     * Service index (index into the run items, starting at 0).
     */
    @NotNull(message = "Service index must not be empty")
    private Integer index;
}
