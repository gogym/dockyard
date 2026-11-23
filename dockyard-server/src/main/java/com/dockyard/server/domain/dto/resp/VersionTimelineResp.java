package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Version timeline node (version info of a successful deployment)
 */
@Data
@Builder
public class VersionTimelineResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Task ID (used for version diff and log navigation)
     */
    private Long taskId;

    /**
     * Image version tag
     */
    private String tag;

    /**
     * Spring profile
     */
    private String profile;

    /**
     * Trigger type: manual/rollback/webhook/cron etc.
     */
    private String triggerType;

    /**
     * Triggered by
     */
    private String triggerBy;

    /**
     * Deploy completion time
     */
    private String endTime;

    /**
     * Cost (milliseconds)
     */
    private Long costMs;
}
