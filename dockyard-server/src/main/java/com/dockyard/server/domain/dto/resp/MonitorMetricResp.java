package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Server resource metric response (shared by real-time collection and history snapshots)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class MonitorMetricResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long serverId;

    private String serverName;

    /** Whether collection succeeded */
    private boolean success;

    /** Hint message on failure/unsupported */
    private String message;

    /** OS identifier */
    private String os;

    /** CPU usage (%) */
    private Double cpuPercent;

    /** Total memory (bytes) */
    private Long memTotal;

    /** Used memory (bytes) */
    private Long memUsed;

    /** Memory usage (%) */
    private Double memPercent;

    /** Total disk (bytes) */
    private Long diskTotal;

    /** Used disk (bytes) */
    private Long diskUsed;

    /** Disk usage (%) */
    private Double diskPercent;

    /** 1-minute load average */
    private Double loadAvg;

    /** CPU logical core count (for load saturation conversion) */
    private Integer cpuCores;

    /** CPU model (from /proc/cpuinfo model name) */
    private String cpuModel;

    /** CPU current frequency (MHz, from /proc/cpuinfo cpu MHz) */
    private Double cpuMhz;

    /** Collection time (yyyy-MM-dd HH:mm:ss) */
    private String collectedAt;
}
