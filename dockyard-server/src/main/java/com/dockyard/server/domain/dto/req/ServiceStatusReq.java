package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Service container status query request (docker compose ps of the service on the given
 * server).
 */
@Data
public class ServiceStatusReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Target server ID.
     */
    @NotNull(message = "Server must not be empty")
    private Long serverId;

    /**
     * Service ID.
     */
    @NotNull(message = "Service must not be empty")
    private Long serviceId;
}
