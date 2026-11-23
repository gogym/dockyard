package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.Builder;
import lombok.Data;
import lombok.NoArgsConstructor;

import java.io.Serializable;
import java.util.List;

/**
 * Role info response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class RoleResp implements Serializable {

    private static final long serialVersionUID = 1L;

    private Long id;

    private String code;

    private String name;

    /**
     * Permission list; '*' means all permissions
     */
    private List<String> permissions;

    private String remark;

    private Integer status;

    private String createdAt;
}
