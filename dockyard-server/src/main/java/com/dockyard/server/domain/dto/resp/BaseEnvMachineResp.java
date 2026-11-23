package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * Base environment machine probe result (state of all runtime tools on one machine, for the
 * health card overview).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BaseEnvMachineResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Machine ID (null = platform local machine).
     */
    private Long serverId;

    private String serverName;

    /**
     * Whether this is the platform local machine.
     */
    private Boolean isLocal;

    /**
     * Whether the platform runs inside a container (when deployed inside Docker/K8s, the
     * "platform local" probe looks at the in-container environment, which may differ from
     * the SSH probe of the host; the frontend shows a hint accordingly).
     */
    private Boolean inContainer;

    /**
     * Operating system: windows / linux / macos / unknown.
     */
    private String os;

    /**
     * Probe failure reason (SSH connection failure, etc.); when non-empty, items is empty.
     */
    private String error;

    /**
     * Probe results per tool.
     */
    private List<BaseEnvItemResp> items;
}
