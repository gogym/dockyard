package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;
import java.io.Serializable;

/**
 * Audit log response.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuditResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String action;

    private String targetType;

    private Long targetId;

    private String targetName;

    private String detail;

    private String operator;

    private String operatorIp;

    /**
     * Execution result: success / failed.
     */
    private String status;

    /**
     * Request method (empty when not HTTP-triggered).
     */
    private String requestMethod;

    /**
     * Request URI (empty when not HTTP-triggered).
     */
    private String requestUri;

    /**
     * Business method duration (milliseconds).
     */
    private Long durationMs;

    /**
     * Failure reason summary (set only for failed).
     */
    private String errorMsg;

    /**
     * Before snapshot (set only when the instrumentation already held the old value at hand).
     */
    private String beforeSnapshot;

    /**
     * After snapshot.
     */
    private String afterSnapshot;

    /**
     * Platform instance identifier that produced the record.
     */
    private String instanceId;

    private String createdAt;
}
