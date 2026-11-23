package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotEmpty;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Service batch enable/disable request.
 */
@Data
public class ServiceBatchStatusReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotEmpty(message = "Service ID list must not be empty")
    private List<Long> ids;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @NotNull(message = "Status must not be empty")
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;
}
