package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * Current logged-in user profile response (self-service view, without password)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class ProfileResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String account;

    private String nickname;

    /**
     * Role code list
     */
    private List<String> roles;

    /**
     * Role name list (for display)
     */
    private List<String> roleNames;

    /**
     * Permission list; '*' means all permissions
     */
    private List<String> permissions;

    /**
     * Whether super admin (config-file fallback account, or a role holding the '*' permission)
     */
    private Boolean superAdmin;

    private String remark;

    /**
     * Status: 1-enabled 0-disabled
     */
    private Integer status;

    private String lastLoginAt;

    private String createdAt;
}
