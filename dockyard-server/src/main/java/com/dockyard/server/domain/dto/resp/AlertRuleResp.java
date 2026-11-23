package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Monitor alert rule response.
 */
@Data
@Builder
public class AlertRuleResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * Server ID (0 = all servers).
     */
    private Long serverId;

    /**
     * Server name (empty when serverId = 0/all).
     */
    private String serverName;

    /**
     * Metric: cpu/mem/disk.
     */
    private String metric;

    /**
     * Comparator: gt (greater than) / lt (less than).
     */
    private String comparator;

    /**
     * Threshold (percentage).
     */
    private Double threshold;

    /**
     * Cooldown period (minutes).
     */
    private Integer cooldownMinutes;

    /**
     * Whether enabled: 1-enabled, 0-disabled.
     */
    private Integer enabled;

}
