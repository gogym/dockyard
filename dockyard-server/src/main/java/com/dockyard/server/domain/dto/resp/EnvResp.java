package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Environment response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class EnvResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String code;

    private String name;

    private Integer sortOrder;

    /**
     * Promotion source environment ID (NULL = can be deployed directly)
     */
    private Long promoteFrom;

    /**
     * Promotion source environment name (for display, NULL = can be deployed directly)
     */
    private String promoteFromName;

    private Integer requireApproval;

    private Integer windowEnabled;

    /**
     * Window start (HH:mm:ss)
     */
    private String windowStart;

    /**
     * Window end (HH:mm:ss)
     */
    private String windowEnd;

    private String windowDays;

    /**
     * Whether currently in a freeze period (includes the lazy unfreeze result after freeze_until expires)
     */
    private Integer frozen;

    private String frozenReason;

    /**
     * Auto-unfreeze time (date-time string in HH:mm:ss format)
     */
    private String freezeUntil;

    private Integer status;

    private String createdAt;

    private String updatedAt;

    /**
     * Service x environment config item (returned by the service env config query)
     */
    @Data
    @Builder
    @NoArgsConstructor
    @AllArgsConstructor
    public static class ServiceEnvItem implements Serializable {

        private static final long serialVersionUID = 1L;

        private Long envId;

        private String envCode;

        private String envName;

        private Long serverId;

        private String tag;

        private String profile;
    }
}
