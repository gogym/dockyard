package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.io.Serializable;

/**
 * Audit log paged query request.
 */
@Data
@EqualsAndHashCode(callSuper = true)
public class AuditListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Action (exact match, optional).
     */
    private String action;

    /**
     * Operator (fuzzy match, optional).
     */
    private String operator;

    /**
     * Target type: task/service/toolchain/system (exact match, optional).
     */
    private String targetType;

    /**
     * Target ID (exact match, optional).
     */
    private Long targetId;

    /**
     * Begin time (millisecond timestamp, inclusive).
     */
    @Min(value = 0, message = "Invalid timestamp")
    @Max(value = 9999999999999L, message = "Invalid timestamp")
    private Long beginTime;

    /**
     * End time (millisecond timestamp, inclusive).
     */
    @Min(value = 0, message = "Invalid timestamp")
    @Max(value = 9999999999999L, message = "Invalid timestamp")
    private Long endTime;
}
