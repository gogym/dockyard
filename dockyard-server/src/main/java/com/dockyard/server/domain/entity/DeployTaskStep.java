package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deploy task step entity (per-step pipeline execution status, data source for the frontend step bar)
 */
@Data
@TableName("t_deploy_task_step")
public class DeployTaskStep implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Task ID
     */
    private Long taskId;

    /**
     * Step number (1-based, in config order)
     */
    private Integer stepNo;

    /**
     * Step name
     */
    private String name;

    /**
     * Step type: git_checkout/script/docker_login/docker_build/docker_push/compose_deploy/health_check
     */
    private String type;

    /**
     * Status: pending-pending, running-running, success-success, failed-failed, skipped-skipped
     */
    private String status;

    /**
     * Failure reason
     */
    private String errorMsg;

    /**
     * Start time
     */
    private LocalDateTime startTime;

    /**
     * End time
     */
    private LocalDateTime endTime;

    /**
     * First log line number of this step
     */
    private Integer logStartLine;

    /**
     * Last log line number of this step
     */
    private Integer logEndLine;
}
