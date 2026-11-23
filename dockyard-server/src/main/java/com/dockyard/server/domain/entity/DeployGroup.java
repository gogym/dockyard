package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Service orchestration group entity (services in the group release serially in order)
 */
@Data
@TableName("t_deploy_group")
public class DeployGroup implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Group name (unique)
     */
    private String name;

    /**
     * Remark
     */
    private String remark;

    /**
     * Ordered service list of the group (JSON array [{serviceId,serverId,tag,serviceName,serverName}])
     */
    private String items;

    /**
     * Failure policy: abort stops the rest (default) / continue skips the failure and goes on
     */
    private String failPolicy;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
