package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.Data;
import lombok.EqualsAndHashCode;
import java.io.Serializable;

/**
 * Build toolchain list request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class ToolchainListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Toolchain name (fuzzy match).
     */
    private String name;

    /**
     * Type: jdk / maven / node / gradle; empty = all.
     */
    private String type;

    /**
     * Status: 1-enabled, 0-disabled; empty = query all.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status;

    /**
     * Owning machine ID: 0 = platform local machine (server_id stored as null), >0 = build
     * machine, empty = all.
     */
    @Min(value = 0, message = "Invalid machine ID")
    private Long serverId;
}
