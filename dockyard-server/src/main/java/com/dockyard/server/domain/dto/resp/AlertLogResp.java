package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Monitor alert log response.
 */
@Data
@Builder
public class AlertLogResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * Triggered rule ID.
     */
    private Long ruleId;

    /**
     * Server ID.
     */
    private Long serverId;

    /**
     * Server name (snapshot).
     */
    private String serverName;

    /**
     * Metric: cpu/mem/disk.
     */
    private String metric;

    /**
     * Comparator snapshot.
     */
    private String comparator;

    /**
     * Threshold snapshot.
     */
    private Double threshold;

    /**
     * Actual value at trigger time.
     */
    private Double actualValue;

    /**
     * Alert description.
     */
    private String message;

    /**
     * Whether a notification was pushed: 1-yes, 0-no.
     */
    private Integer notified;

    /**
     * Alert time (yyyy-MM-dd HH:mm:ss).
     */
    private String createdAt;
}
