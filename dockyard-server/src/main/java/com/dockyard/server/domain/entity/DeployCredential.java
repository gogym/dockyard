package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deploy credential entity (centrally managed; pipeline steps reference by name)
 */
@Data
@TableName("t_deploy_credential")
public class DeployCredential implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Credential name (unique; referenced by pipelines)
     */
    private String name;

    /**
     * Type: git_token-repo token, registry-image registry, username_password-account
     * password, secret-generic secret
     */
    private String type;

    /**
     * Username (for registry/username_password types)
     */
    private String username;

    /**
     * Secret ciphertext (enc1: prefix AES-GCM)
     */
    private String secret;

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
