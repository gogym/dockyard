package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Trigger log entity (webhook / cron / manual triggers all leave a trace)
 */
@Data
@TableName("t_deploy_trigger_log")
public class DeployTriggerLog implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Trigger source: webhook / cron / manual
     */
    private String source;

    /**
     * Service ID
     */
    private Long serviceId;

    /**
     * Service name
     */
    private String serviceName;

    /**
     * Trigger branch/tag (the ref of the webhook event; empty otherwise)
     */
    private String branch;

    /**
     * Trigger result: success-task created, skipped-skipped, failed-failed
     */
    private String result;

    /**
     * Result message (failure reason / skip reason / success message)
     */
    private String message;

    /**
     * Associated deploy task ID (set when the task was created successfully)
     */
    private Long taskId;

    /**
     * Trigger user / trigger identity
     */
    private String triggerBy;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;
}
