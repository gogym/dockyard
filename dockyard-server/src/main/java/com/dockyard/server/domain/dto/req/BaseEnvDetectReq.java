package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Base environment detection request (runtime tools such as Git / Docker / Docker Compose /
 * Git Bash).
 * <p>
 * The machine being probed is decided by serverId: empty probes the platform local machine,
 * otherwise the specified build machine is probed over SSH.
 */
@Data
public class BaseEnvDetectReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Build machine server ID (empty means the platform local machine).
     */
    private Long serverId;
}
