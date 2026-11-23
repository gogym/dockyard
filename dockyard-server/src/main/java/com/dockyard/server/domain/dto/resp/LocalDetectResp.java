package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Platform local-machine detection result (host info + candidate intranet IPs,
 * used when creating a "local platform" server in the drawer)
 */
@Data
@Builder
public class LocalDetectResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Hostname
     */
    private String hostname;

    /**
     * Operating system
     */
    private String os;

    /**
     * Candidate IPs: non-loopback IPv4 (site-local first, deduplicated and sorted)
     */
    private List<String> ips;

    /**
     * Whether a built-in local-platform record already exists (the frontend disables creation when present)
     */
    private Boolean exists;

    /**
     * Whether the platform process runs inside a container (in-container "local" = the container
     * environment; host paths must be mounted before they can be probed or built)
     */
    private Boolean inContainer;
}
