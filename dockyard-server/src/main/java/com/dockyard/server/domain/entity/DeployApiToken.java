package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * API Token entity (OpenAPI credential; stored as hash, plaintext never persisted)
 */
@Data
@TableName("t_deploy_api_token")
public class DeployApiToken implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Owning user ID
     */
    private Long userId;

    /**
     * Owning account (redundant, for list display)
     */
    private String account;

    /**
     * Token name (purpose note)
     */
    private String name;

    /**
     * Plaintext prefix (for display identification, e.g. dy_Ab3dE...)
     */
    private String tokenPrefix;

    /**
     * SHA-256 hash (hex, 64 chars)
     */
    private String tokenHash;

    /**
     * Granted scope (comma-separated permission points; empty = login identity only,
     * may access read-only endpoints without permission annotations)
     */
    private String scope;

    /**
     * Status: 1-enabled 0-revoked
     */
    private Integer status;

    /**
     * Expiration time (empty = never expires)
     */
    private LocalDateTime expiresAt;

    /**
     * Last used time (throttled update)
     */
    private LocalDateTime lastUsedAt;

    /**
     * Last used IP
     */
    private String lastUsedIp;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
