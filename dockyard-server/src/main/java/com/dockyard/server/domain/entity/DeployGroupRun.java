package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Orchestration group release run record entity (serial scheduling state machine:
 * which service is currently being executed)
 */
@Data
@TableName("t_deploy_group_run")
public class DeployGroupRun implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Group ID
     */
    private Long groupId;

    /**
     * Group name (redundant, keeps history intact after deletion)
     */
    private String groupName;

    /**
     * Status: running-releasing, success-all succeeded, failed-stopped on failure
     */
    private String status;

    /**
     * Index of the service currently being executed (0-based, index into itemsSnapshot)
     */
    private Integer currentIndex;

    /**
     * Service snapshot of the group at release time (JSON array; shields an in-flight
     * release from mid-run config changes)
     */
    private String itemsSnapshot;

    /**
     * Deploy task IDs per service (JSON array, indices aligned with itemsSnapshot)
     */
    private String taskIds;

    /**
     * Failure reason
     */
    private String errorMsg;

    /**
     * Triggered by
     */
    private String triggerBy;

    /**
     * Start time
     */
    private LocalDateTime startTime;

    /**
     * End time
     */
    private LocalDateTime endTime;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;
}
