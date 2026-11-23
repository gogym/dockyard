package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.NotNull;
import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * Toolchain deletion request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class ToolchainDeleteReq implements Serializable {

    private static final long serialVersionUID = 1L;

    @NotNull(message = "ID must not be empty")
    private Long id;

    /**
     * Whether to force delete: deletes even when referenced by services, and automatically
     * cleans toolchainIds references in service pipeline steps.
     */
    private Boolean force = false;
}
