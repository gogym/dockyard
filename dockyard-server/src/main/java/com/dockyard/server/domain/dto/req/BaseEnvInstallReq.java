package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Base environment one-click install request (platform local machine only; build machines
 * do not support remote installation).
 */
@Data
public class BaseEnvInstallReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Tool key: git / gitbash (Git Bash is installed together with Git for Windows; the two are equivalent).
     */
    private String key;

    /**
     * Must be empty (only online installation on the platform local machine is supported).
     */
    private Long serverId;
}
