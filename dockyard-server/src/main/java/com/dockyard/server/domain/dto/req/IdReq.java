package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;

import java.io.Serializable;

/**
 * Generic ID request.
 */
@Data
public class IdReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "ID must not be empty")
    private Long id;
}
