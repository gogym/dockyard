package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.io.Serializable;

/**
 * Credential list query request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class CredentialListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Credential name (fuzzy match).
     */
    private String name;

    /**
     * Type (exact match).
     */
    private String type;

    /**
     * Status: 1-enabled, 0-disabled; empty = query all.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;
}
