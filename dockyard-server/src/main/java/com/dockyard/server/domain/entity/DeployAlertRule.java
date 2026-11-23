package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Monitor threshold alert rule entity
 */
@Data
@TableName("t_deploy_alert_rule")
public class DeployAlertRule implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Server ID (0 = all servers)
     */
    private Long serverId;

    /**
     * Metric: cpu/mem/disk (usage percentage)
     */
    private String metric;

    /**
     * Comparator: gt greater than / lt less than
     */
    private String comparator;

    /**
     * Threshold (percentage)
     */
    private Double threshold;

    /**
     * Cooldown period (minutes); no repeated alerts within the cooldown window
     */
    private Integer cooldownMinutes;

    /**
     * Whether enabled: 1 enabled 0 disabled
     */
    private Integer enabled;

    private LocalDateTime createdAt;

    private LocalDateTime updatedAt;
}
