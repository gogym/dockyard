package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Trigger config and next fire time response (one row per service with triggers enabled)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TriggerScheduleResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long serviceId;

    private String serviceName;

    private String displayName;

    /** Service status: 1-enabled 0-disabled */
    private Integer status;

    /** Whether webhook is enabled */
    private Integer webhookEnabled;

    /** Webhook branch matching rule */
    private String webhookBranch;

    /** Whether scheduled build is enabled */
    private Integer cronEnabled;

    /** Cron expression */
    private String cronExpression;

    /** Next fire time (set when the cron is valid and enabled, yyyy-MM-dd HH:mm:ss) */
    private String nextFireTime;

    /** Last trigger result: success / skipped / failed, empty when no record */
    private String lastResult;

    /** Last trigger time */
    private String lastTriggerAt;
}
