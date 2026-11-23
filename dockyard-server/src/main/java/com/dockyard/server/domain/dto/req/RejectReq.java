package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import java.io.Serializable;

/**
 * Approval rejection request.
 */
@Data
public class RejectReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Task ID.
     */
    @NotNull(message = "Task ID must not be empty")
    private Long id;

    /**
     * Rejection reason (optional).
     */
    private String reason;
}
