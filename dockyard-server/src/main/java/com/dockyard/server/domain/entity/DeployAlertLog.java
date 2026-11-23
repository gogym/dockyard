package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Monitor threshold alert record entity
 */
@Data
@TableName("t_deploy_alert_log")
public class DeployAlertLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Matched rule ID
     */
    private Long ruleId;

    /**
     * Server ID
     */
    private Long serverId;

    /**
     * Server name (snapshot)
     */
    private String serverName;

    /**
     * Metric: cpu/mem/disk
     */
    private String metric;

    /**
     * Comparator snapshot
     */
    private String comparator;

    /**
     * Threshold snapshot
     */
    private Double threshold;

    /**
     * Actual value when triggered
     */
    private Double actualValue;

    /**
     * Alert description
     */
    private String message;

    /**
     * Whether notification pushed: 1 yes 0 no
     */
    private Integer notified;

    private LocalDateTime createdAt;
}
