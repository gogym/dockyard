package com.dockyard.server.domain.dto.req;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.io.Serializable;

/**
 * User list query request.
 */
@Data
@EqualsAndHashCode(callSuper = false)
public class UserListReq extends PageReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Account (fuzzy match).
     */
    private String account;

    /**
     * Nickname (fuzzy match).
     */
    private String nickname;

    /**
     * Status: 1-enabled, 0-disabled; empty = query all.
     */
    private Integer status;
}
