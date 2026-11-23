package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Task step response (per-step pipeline execution status, data source for the step bar)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskStepResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Step number (1-based)
     */
    private Integer stepNo;

    private String name;

    private String type;

    /**
     * Status: pending / running / success / failed / skipped
     */
    private String status;

    private String errorMsg;

    private String startTime;

    private String endTime;

    /**
     * First log line number of this step
     */
    private Integer logStartLine;

    /**
     * Last log line number of this step
     */
    private Integer logEndLine;
}
