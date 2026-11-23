package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Orchestration group release run record (data source for progress display)
 */
@Data
@Builder
public class GroupRunResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private Long groupId;

    private String groupName;

    /**
     * Status: running/success/failed
     */
    private String status;

    /**
     * Index of the service currently being executed (0-based)
     */
    private Integer currentIndex;

    /**
     * Execution details of the services in the group (snapshot + task status join)
     */
    private List<GroupRunItem> items;

    private String triggerBy;

    private String startTime;

    private String endTime;

    private String errorMsg;

    /**
     * Execution details of a single service
     */
    @Data
    @Builder
    public static class GroupRunItem implements Serializable {

        private static final long serialVersionUID = 1L;

        private String serviceName;

        private String serverName;

        private String tag;

        /**
         * Corresponding deploy task ID (null when not started)
         */
        private Long taskId;

        /**
         * Task status (pending/running/awaiting_approval/success/failed/canceled)
         */
        private String taskStatus;

        private String taskError;
    }
}
