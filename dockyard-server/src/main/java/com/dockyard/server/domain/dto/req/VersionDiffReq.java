package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Version diff request (compares the step snapshots of two tasks).
 */
@Data
public class VersionDiffReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Left (old version) task ID.
     */
    @NotNull(message = "Old version task ID must not be empty")
    private Long leftTaskId;

    /**
     * Right (new version) task ID.
     */
    @NotNull(message = "New version task ID must not be empty")
    private Long rightTaskId;
}
