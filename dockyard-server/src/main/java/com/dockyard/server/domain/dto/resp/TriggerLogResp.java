package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Trigger log response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TriggerLogResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /** Trigger source: webhook / cron / manual */
    private String source;

    private Long serviceId;

    private String serviceName;

    private String branch;

    /** Result: success / skipped / failed */
    private String result;

    private String message;

    private Long taskId;

    private String triggerBy;

    private String createdAt;
}
