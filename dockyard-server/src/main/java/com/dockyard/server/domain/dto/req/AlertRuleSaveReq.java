package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Monitor alert rule save request (create/update).
 */
@Data
public class AlertRuleSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Rule ID (empty = create).
     */
    private Long id;

    /**
     * Server ID (0 = all servers).
     */
    private Long serverId;

    /**
     * Metric: cpu/mem/disk.
     */
    @NotBlank(message = "Metric must not be empty")
    private String metric;

    /**
     * Comparator: gt (greater than) / lt (less than).
     */
    @NotBlank(message = "Comparator must not be empty")
    private String comparator;

    /**
     * Threshold (percentage).
     */
    @NotNull(message = "Threshold must not be empty")
    private Double threshold;

    /**
     * Cooldown period in minutes (default 30).
     */
    private Integer cooldownMinutes;

    /**
     * Whether enabled: 1 enabled, 0 disabled.
     */
    private Integer enabled;
}
