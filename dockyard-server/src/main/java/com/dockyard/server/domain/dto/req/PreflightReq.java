package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Pre-deploy preflight request.
 */
@Data
public class PreflightReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Target server ID.
     */
    @NotNull(message = "Server must not be empty")
    private Long serverId;

    /**
     * Service IDs to deploy.
     */
    @NotEmpty(message = "Service list must not be empty")
    private List<Long> serviceIds;
}
