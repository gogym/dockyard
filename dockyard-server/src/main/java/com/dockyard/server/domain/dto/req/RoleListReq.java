package com.dockyard.server.domain.dto.req;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * Role list query request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class RoleListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Role code (fuzzy match).
     */
    private String code;

    /**
     * Role name (fuzzy match).
     */
    private String name;

    /**
     * Status: 1-enabled, 0-disabled; empty = query all.
     */
    private Integer status;
}
