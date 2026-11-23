package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Orchestration group info
 */
@Data
@Builder
public class GroupResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String name;

    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Ordered list of services in the group
     */
    private List<GroupItem> items;

    /**
     * Failure policy: abort stops the rest (default) / continue skips the failure and goes on
     */
    private String failPolicy;

    private String createdAt;

    private String updatedAt;

    /**
     * Single service item in the group (with display redundancy)
     */
    @Data
    @Builder
    public static class GroupItem implements Serializable {

        private static final long serialVersionUID = 1L;

        private Long serviceId;

        private Long serverId;

        /**
         * Image tag (empty = use the service default tag)
         */
        private String tag;
    }
}
