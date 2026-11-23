package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Base environment single-item probe result (install state of one runtime tool on one machine).
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class BaseEnvItemResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Tool key: git / docker / compose / gitbash.
     */
    private String key;

    /**
     * Operating system: windows / linux / macos / unknown.
     */
    private String os;

    /**
     * Whether installed.
     */
    private Boolean installed;

    /**
     * Version line (e.g. git version 2.45.1.windows.1).
     */
    private String version;

    /**
     * Whether the Docker daemon is reachable (meaningful only for docker; null when not installed).
     */
    private Boolean daemonOk;

    /**
     * Whether one-click install on the platform local machine is supported (true only when
     * not installed and a usable package manager exists).
     */
    private Boolean installable;

    /**
     * Command the one-click install will run (shown in the frontend confirm dialog).
     */
    private String installCommand;

    /**
     * Installation guide command (per operating system, copyable into a terminal).
     */
    private String guideCommand;

    /**
     * Official installation docs URL.
     */
    private String guideUrl;
}
