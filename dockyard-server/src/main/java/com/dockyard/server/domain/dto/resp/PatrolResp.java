package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Service health patrol result response
 */
@Data
@Builder
public class PatrolResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * Service ID
     */
    private Long serviceId;

    /**
     * Service name (snapshot)
     */
    private String serviceName;

    /**
     * Deploy server ID
     */
    private Long serverId;

    /**
     * Deploy server name (snapshot)
     */
    private String serverName;

    /**
     * Result: healthy/unhealthy/skipped
     */
    private String status;

    /**
     * Patrol message (failure reason / skip reason)
     */
    private String message;

    /**
     * Probe cost (milliseconds)
     */
    private Long costMs;

    /**
     * Patrol time (yyyy-MM-dd HH:mm:ss)
     */
    private String checkedAt;
}
