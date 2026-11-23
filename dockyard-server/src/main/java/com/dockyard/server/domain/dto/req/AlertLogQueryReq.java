package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Monitor alert log query request.
 */
@Data
public class AlertLogQueryReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID (empty = all servers).
     */
    private Long serverId;

    /**
     * Maximum number of rows to return (default 100, max 500).
     */
    private Integer limit;
}
