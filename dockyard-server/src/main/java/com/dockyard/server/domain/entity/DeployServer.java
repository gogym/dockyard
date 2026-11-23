package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Target server entity
 */
@Data
@TableName("t_deploy_server")
public class DeployServer implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Server name (unique)
     */
    private String name;

    /**
     * Server address (IP or domain)
     */
    private String host;

    /**
     * SSH port
     */
    private Integer sshPort;

    /**
     * SSH username
     */
    private String sshUser;

    /**
     * Auth type: password-password, private_key-private key
     */
    private String authType;

    /**
     * Credential ciphertext (AES-encrypted password or private key)
     */
    private String credential;

    /**
     * Role: target-deploy only, builder-build only, both (empty treated as target for legacy data)
     */
    private String role;

    /**
     * Built-in local-platform record: 1 yes 0 no (system built-in, cannot be edited/deleted;
     * build steps execute directly on the local machine)
     */
    private Integer isLocal;

    /**
     * Owning environment ID (NULL = not managed by an environment, keeps current behavior)
     */
    private Long envId;

    /**
     * Remark
     */
    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
