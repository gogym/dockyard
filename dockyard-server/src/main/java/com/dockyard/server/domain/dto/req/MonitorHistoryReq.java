package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Resource monitoring history query request.
 */
@Data
public class MonitorHistoryReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID.
     */
    @NotNull(message = "Server ID must not be empty")
    private Long serverId;

    /**
     * Begin time (millisecond timestamp, optional).
     */
    private Long beginTime;

    /**
     * End time (millisecond timestamp, optional).
     */
    private Long endTime;

    /**
     * Maximum rows to return (default 500, max 5000).
     */
    private Integer limit;
}
