package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Task log query request.
 */
@Data
public class TaskLogReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Task ID must not be empty")
    private Long taskId;

    /**
     * Starting line number (returns lines after it; 0 = from the first line; used for
     * incremental fetching).
     */
    @Min(value = 0, message = "Invalid starting line number")
    private Integer fromLine = 0;
}
