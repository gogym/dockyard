package com.dockyard.server.domain.dto.req;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * Trigger log paged query request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class TriggerLogPageReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Trigger source: webhook / cron / manual; empty = all.
     */
    private String source;

    /**
     * Service name (fuzzy match).
     */
    private String serviceName;

    /**
     * Trigger result: success / skipped / failed; empty = all.
     */
    private String result;

    /**
     * Begin time (millisecond timestamp, optional).
     */
    private Long beginTime;

    /**
     * End time (millisecond timestamp, optional).
     */
    private Long endTime;
}
