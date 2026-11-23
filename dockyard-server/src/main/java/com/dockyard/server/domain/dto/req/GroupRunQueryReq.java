package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;

/**
 * Orchestration group release run query request (empty groupId = all).
 */
@Data
public class GroupRunQueryReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Orchestration group ID (empty = all).
     */
    private Long groupId;

    /**
     * Status filter: running/success/failed.
     */
    @Size(max = 16)
    private String status;
}
