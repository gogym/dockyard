package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Service environment config query request.
 */
@Data
public class ServiceEnvQueryReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "Service ID must not be empty")
    private Long serviceId;
}
