package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Deploy task response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class TaskResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private Long serverId;

    private String serverName;

    private Long serviceId;

    private String serviceName;

    /**
     * Target environment ID of the deployment (empty for historical tasks)
     */
    private Long envId;

    private String action;

    private String deployTag;

    private String profile;

    private String jvmOpts;

    private String triggerType;

    private String triggerBy;

    /**
     * Status: pending/running/success/failed
     */
    private String status;

    private String errorMsg;

    private String startTime;

    private String endTime;

    private Long costMs;

    private String createdAt;

    /**
     * Pipeline step statuses (filled by detail/create; not filled by the page list)
     */
    private List<TaskStepResp> steps;
}
