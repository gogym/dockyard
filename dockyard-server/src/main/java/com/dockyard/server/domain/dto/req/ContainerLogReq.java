package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Container runtime log fetch request (docker compose logs --tail).
 */
@Data
public class ContainerLogReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID (the built-in local record = platform local machine, executed without SSH).
     */
    private Long serverId;

    /**
     * Service ID.
     */
    private Long serviceId;

    /**
     * Fetch the most recent N lines (empty = backend default; upper bound trimmed by the backend).
     */
    private Integer tail;
}
