package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Service health patrol result entity
 */
@Data
@TableName("t_deploy_health_patrol")
public class DeployHealthPatrol implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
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
     * Patrol time
     */
    private LocalDateTime checkedAt;

    private LocalDateTime createdAt;
}
