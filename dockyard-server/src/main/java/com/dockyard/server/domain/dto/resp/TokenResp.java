package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * API Token info (without plaintext)
 */
@Data
@Builder
public class TokenResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    /**
     * Token name
     */
    private String name;

    /**
     * Plaintext prefix (for identification)
     */
    private String tokenPrefix;

    /**
     * Granted scope (comma-separated permission points)
     */
    private String scope;

    /**
     * Status: 1-enabled 0-revoked
     */
    private Integer status;

    /**
     * Expiration time (empty = never expires)
     */
    private String expiresAt;

    /**
     * Last used time
     */
    private String lastUsedAt;

    /**
     * Last used IP
     */
    private String lastUsedIp;

    /**
     * Creation time
     */
    private String createdAt;
}
