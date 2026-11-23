package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Deploy efficiency (DORA) report query request.
 */
@Data
public class DoraReportReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Statistics window in days (default 30, max 180).
     */
    private Integer days;

    /**
     * Service ID (empty = all services).
     */
    private Long serviceId;

    /**
     * Environment ID (empty = all environments).
     */
    private Long envId;
}
