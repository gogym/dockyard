package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Generic server ID request (empty serverId = platform local machine; when pointing to the
 * built-in local record, the backend also executes locally).
 */
@Data
public class ServerIdReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID (empty = platform local machine).
     */
    private Long serverId;
}
