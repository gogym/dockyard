package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Service x environment deploy config (one row per service per environment:
 * target server/tag/profile)
 */
@Data
@TableName("t_deploy_service_env")
public class DeployServiceEnv implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Service ID
     */
    private Long serviceId;

    /**
     * Environment ID
     */
    private Long envId;

    /**
     * Deploy target server ID for this environment
     */
    private Long serverId;

    /**
     * Image tag for this environment (empty = service default tag)
     */
    private String tag;

    /**
     * Spring profile for this environment (empty = keep the server .env)
     */
    private String profile;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
