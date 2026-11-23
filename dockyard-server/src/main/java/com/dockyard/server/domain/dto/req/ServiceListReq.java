package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.io.Serializable;

/**
 * Service list request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class ServiceListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Service identifier (fuzzy match).
     */
    private String name;

    /**
     * Service type: backend / frontend / infra; empty = all.
     */
    private String serviceType;

    /**
     * Status: 1-enabled, 0-disabled; empty = query all.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;
}
