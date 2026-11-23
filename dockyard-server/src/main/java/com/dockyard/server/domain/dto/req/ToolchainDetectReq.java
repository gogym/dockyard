package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Toolchain auto-detection request.
 * <p>
 * The machine being scanned is decided by serverId: empty scans the platform local machine,
 * otherwise the specified build machine is scanned over SSH.
 */
@Data
public class ToolchainDetectReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Type: jdk / maven / node / gradle; empty = detect all types.
     */
    private String type;

    /**
     * Build machine server ID (empty = platform local machine).
     */
    private Long serverId;
}
