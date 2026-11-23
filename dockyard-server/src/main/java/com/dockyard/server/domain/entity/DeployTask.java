package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deploy task entity
 */
@Data
@TableName("t_deploy_task")
public class DeployTask implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Target server ID
     */
    private Long serverId;

    /**
     * Server name (redundant, keeps history intact after the server is deleted)
     */
    private String serverName;

    /**
     * Service ID
     */
    private Long serviceId;

    /**
     * Service identifier (redundant, keeps history intact after the service is deleted)
     */
    private String serviceName;

    /**
     * Target environment ID of the deployment (empty for historical tasks)
     */
    private Long envId;

    /**
     * Action: update-deploy, restart-restart, stop-stop, start-start
     */
    private String action;

    /**
     * Image version tag
     */
    private String deployTag;

    /**
     * Branch/tag override (when non-empty, replaces the branch of the git_checkout step at
     * deploy time; source management linked deploy)
     */
    private String branchOverride;

    /**
     * Spring profile; when empty, keeps the server .env config
     */
    private String profile;

    /**
     * JVM options (e.g. -Xms1g -Xmx2g)
     */
    private String jvmOpts;

    /**
     * Pipeline step definitions frozen at execution time (JSON array; shields running tasks
     * from mid-run config changes)
     */
    private String stepsSnapshot;

    /**
     * Trigger type: manual-manual, rollback-rollback
     */
    private String triggerType;

    /**
     * Triggered by
     */
    private String triggerBy;

    /**
     * Status: pending-pending, running-running, success-success, failed-failed
     */
    private String status;

    /**
     * Failure reason (including the failed step)
     */
    private String errorMsg;

    /**
     * Source task ID for resume-from-breakpoint (empty = a normal task)
     */
    private Long retryFromTaskId;

    /**
     * Starting step number for resume-from-breakpoint (reserved field; currently computed
     * automatically from the succeeded steps of the original task)
     */
    private Integer retryFromStepNo;

    /**
     * Execution start time
     */
    private LocalDateTime startTime;

    /**
     * Execution end time
     */
    private LocalDateTime endTime;

    /**
     * Cost (milliseconds)
     */
    private Long costMs;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
