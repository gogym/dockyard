package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Rollback request.
 */
@Data
public class RollbackReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Target server must not be empty")
    private Long serverId;

    @NotNull(message = "Service must not be empty")
    private Long serviceId;

    /**
     * Rollback target version tag; empty = automatically use the service's latest successful
     * deploy version.
     */
    private String deployTag;
}
