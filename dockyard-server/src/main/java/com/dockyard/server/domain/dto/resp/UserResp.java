package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * User info response (for the admin list, without password)
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class UserResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String account;

    private String nickname;

    /**
     * Role ID list
     */
    private List<Long> roleIds;

    /**
     * Role name list (for display)
     */
    private List<String> roleNames;

    private String remark;

    private Integer status;

    private String lastLoginAt;

    private String createdAt;
}
