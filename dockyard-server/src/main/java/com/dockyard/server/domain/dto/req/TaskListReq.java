package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.io.Serializable;

/**
 * Deploy task list request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class TaskListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Server ID.
     */
    private Long serverId;

    /**
     * Service ID.
     */
    private Long serviceId;

    /**
     * Environment ID (empty = all; 0 = tasks not managed in an environment).
     */
    private Long envId;

    /**
     * Service identifier (fuzzy match).
     */
    private String serviceName;

    /**
     * Status: pending/running/success/failed.
     */
    private String status;

    /**
     * Trigger type: manual/webhook/cron/rollback/auto_rollback/retry.
     */
    private String triggerType;

    @Min(value = 0, message = "Invalid timestamp")
    @Max(value = 9999999999999L, message = "Invalid timestamp")
    private Long beginTime;

    @Min(value = 0, message = "Invalid timestamp")
    @Max(value = 9999999999999L, message = "Invalid timestamp")
    private Long endTime;
}
