package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Current logged-in user info response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserInfoResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private String account;

    private String nickname;

    private List<String> roles;

    /**
     * Permission list; '*' means all permissions
     */
    private List<String> permissions;
}
