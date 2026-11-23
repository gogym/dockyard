package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Service health patrol result query request.
 */
@Data
public class PatrolQueryReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Service ID (empty = all services).
     */
    private Long serviceId;

    /**
     * Maximum rows to return (default 100, max 500).
     */
    private Integer limit;
}
