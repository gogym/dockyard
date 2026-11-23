package com.dockyard.server.domain.dto.resp;

import lombok.AllArgsConstructor;
import lombok.NoArgsConstructor;
import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * Login response
 */
@Data
@Builder
@NoArgsConstructor
@AllArgsConstructor
public class LoginResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * JWT Token
     */
    private String token;

    /**
     * Expiration timestamp (milliseconds)
     */
    private Long expiresAt;
}
