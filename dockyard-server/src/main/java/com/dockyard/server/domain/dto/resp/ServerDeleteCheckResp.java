package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Reference check result before deleting a server (for the confirm dialog; does not block deletion)
 */
@Data
@Builder
public class ServerDeleteCheckResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Number of services referencing this server (as build machine or default deploy target)
     */
    private Integer serviceCount;

    /**
     * Names of services referencing this server
     */
    private List<String> serviceNames;

    /**
     * Number of toolchains hosted on this server (local-platform toolchains have a null
     * serverId and are not counted here)
     */
    private Integer toolchainCount;
}
