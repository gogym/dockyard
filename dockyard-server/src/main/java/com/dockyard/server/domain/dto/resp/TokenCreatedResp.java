package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;

/**
 * API Token creation response (the plaintext token is returned only once)
 */
@Data
@Builder
public class TokenCreatedResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Token plaintext (returned only once at creation; the server stores only the hash)
     */
    private String token;

    private Long id;

    private String name;

    private String tokenPrefix;

    private String scope;

    private String expiresAt;
}
