package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Server resource metric history entity (scheduled/manual collection snapshots)
 */
@Data
@TableName("t_deploy_metric")
public class DeployMetric implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Server ID
     */
    private Long serverId;

    /**
     * CPU usage (%)
     */
    private Double cpuPercent;

    /**
     * Total memory (bytes)
     */
    private Long memTotal;

    /**
     * Used memory (bytes)
     */
    private Long memUsed;

    /**
     * Memory usage (%)
     */
    private Double memPercent;

    /**
     * Total disk (bytes, root partition)
     */
    private Long diskTotal;

    /**
     * Used disk (bytes, root partition)
     */
    private Long diskUsed;

    /**
     * Disk usage (%)
     */
    private Double diskPercent;

    /**
     * 1-minute load average
     */
    private Double loadAvg;

    /**
     * CPU logical core count (for load saturation conversion)
     */
    private Integer cpuCores;

    /**
     * CPU model (from /proc/cpuinfo model name)
     */
    private String cpuModel;

    /**
     * CPU current frequency (MHz)
     */
    private Double cpuMhz;

    /**
     * OS identifier (Linux/Darwin etc.)
     */
    private String os;

    /**
     * Collection time
     */
    private LocalDateTime collectedAt;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;
}
