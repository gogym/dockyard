package com.dockyard.server.common.auth;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

/**
 * JWT configuration properties.
 */
@Data
@Component
@ConfigurationProperties(prefix = "dockyard.jwt")
public class JwtProperties {

    /** HMAC signing secret; must be at least 32 characters for HS256 */
    private String secret;

    /** Token TTL in milliseconds; default 24 hours */
    private Long expiration = 86400000L;
}
