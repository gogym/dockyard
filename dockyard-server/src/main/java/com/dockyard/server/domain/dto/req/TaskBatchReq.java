package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Deploy task batch operation request (batch cancel / batch approve).
 */
@Data
public class TaskBatchReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Task ID list; max 100 per call, to keep very large batches from overwhelming the
     * thread pool.
     */
    @NotEmpty(message = "Task ID list must not be empty")
    @Size(max = 100, message = "A single batch operation must not exceed 100 items")
    private List<Long> ids;
}
