package com.dockyard.server.domain.dto.req;

import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Orchestration group save request (create/update).
 */
@Data
public class GroupSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Group ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Group name must not be empty")
    @Size(max = 64, message = "Group name must be at most 64 characters")
    private String name;

    @Size(max = 256, message = "Remark must be at most 256 characters")
    private String remark;

    /**
     * Ordered service list within the group (released serially in order).
     */
    @Valid
    @NotEmpty(message = "Group must contain at least one service")
    private List<GroupItemReq> items;

    /**
     * Failure policy: abort (stop the remaining, default) / continue (skip failures and continue).
     */
    private String failPolicy;

    /**
     * A single service item within the group.
     */
    @Data
    public static class GroupItemReq implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * Service ID.
         */
        private Long serviceId;

        /**
         * Deploy server ID (empty = fall back to the service default server).
         */
        private Long serverId;

        /**
         * Image tag (empty = use the service default tag).
         */
        @Size(max = 64, message = "Image tag must be at most 64 characters")
        private String tag;
    }
}
