package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Operation audit log entity (key actions such as service/toolchain config changes,
 * deploy operations, approvals)
 */
@Data
@TableName("t_deploy_audit")
public class DeployAudit implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Action: see the AuditService.ACTION_CATEGORIES registry (snake_case, e.g.
     * task_create/group_save); actions outside the registry are still stored,
     * only the export category falls back to "other"
     */
    private String action;

    /**
     * Target type: task/service/env/toolchain/credential/server/role/user/group/config/
     * token/notify_channel/alert_rule/patrol/system
     */
    private String targetType;

    /**
     * Target ID
     */
    private Long targetId;

    /**
     * Target name (redundant, keeps history intact after the target is deleted)
     */
    private String targetName;

    /**
     * Detail (text summary)
     */
    private String detail;

    /**
     * Operator account (system actions use "system")
     */
    private String operator;

    /**
     * Operator IP (empty outside HTTP context)
     */
    private String operatorIp;

    /**
     * Result: success = business method returned normally; failed = business method threw
     * (see error_msg for the reason)
     */
    private String status;

    /**
     * Request method (GET/POST; empty for scheduled jobs and other non-HTTP triggers)
     */
    private String requestMethod;

    /**
     * Request URI (empty for non-HTTP triggers)
     */
    private String requestUri;

    /**
     * Business method duration (milliseconds; empty when manual instrumentation did not record it)
     */
    private Long durationMs;

    /**
     * Failure summary (exception type + message, truncated on store, no stack trace)
     */
    private String errorMsg;

    /**
     * Before snapshot (filled only when the instrumentation site already held the old
     * value at hand, e.g. env freeze flag, toolchain version)
     */
    private String beforeSnapshot;

    /**
     * After snapshot (counterpart of before_snapshot)
     */
    private String afterSnapshot;

    /**
     * Source platform instance identifier (locates the writer in multi-instance deployments, see InstanceId)
     */
    private String instanceId;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;
}
