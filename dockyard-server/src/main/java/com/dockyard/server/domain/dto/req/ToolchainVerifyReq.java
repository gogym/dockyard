package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Toolchain path verification request (probes on the owning machine before saving, so the
 * failure reason surfaces up front instead of only after saving).
 */
@Data
public class ToolchainVerifyReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Toolchain type: jdk / maven / node / gradle.
     */
    private String type;

    /**
     * Installation home directory (absolute path).
     */
    private String homePath;

    /**
     * Build machine server ID (empty = platform local machine).
     */
    private Long serverId;
}
