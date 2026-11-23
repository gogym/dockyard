package com.dockyard.server.domain.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.io.Serializable;
import java.time.LocalDateTime;

/**
 * Deploy platform user entity (RBAC)
 */
@Data
@TableName("t_deploy_user")
public class DeployUser implements Serializable {

    private static final long serialVersionUID = 1L;

    @TableId(type = IdType.ASSIGN_ID)
    private Long id;

    /**
     * Login account (unique)
     */
    private String account;

    /**
     * Password digest (BCrypt over the sha256 digest submitted by the frontend)
     */
    private String password;

    /**
     * Nickname / full name
     */
    private String nickname;

    /**
     * Role ID set, comma-separated
     */
    private String roleIds;

    /**
     * Remark
     */
    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    /**
     * Last login time
     */
    private LocalDateTime lastLoginAt;

    /**
     * Session invalidation point: JWTs issued before this time are all void (written on
     * logout, password change, admin password reset). This service does not use Redis,
     * so the inlined JwtUtil provides no token revocation; instead this column is compared
     * against the JWT iat during authentication, and multi-instance deployments sharing the
     * database share the same invalidation baseline
     */
    private LocalDateTime tokenInvalidBefore;

    /**
     * Creation time
     */
    private LocalDateTime createdAt;

    /**
     * Update time
     */
    private LocalDateTime updatedAt;
}
