package com.dockyard.server.common.auth;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;

/**
 * Authenticated identity carried inside the JWT and exposed through {@link UserContext}.
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class AuthTokenInfo implements Serializable {

    private static final long serialVersionUID = 1L;

    /** User ID (0 = the config-file fallback super admin) */
    private Long userId;

    /** Reserved multi-tenancy field; always null in single-tenant deployments */
    private Long tenantId;

    /** Login account */
    private String account;

    /** Display name */
    private String nickname;

    /** Client type that the token was issued for ("jenkins" = this platform) */
    private String clientType;

    /** User status: 1 - active, 2 - disabled */
    private Integer status;
}
