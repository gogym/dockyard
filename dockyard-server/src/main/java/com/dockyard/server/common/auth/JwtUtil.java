package com.dockyard.server.common.auth;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.SignatureAlgorithm;
import io.jsonwebtoken.security.Keys;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * JWT issue/parse utility for the platform's own tokens (HS256, self-issued and self-verified).
 * <p>
 * Simplified from the original shared-secret implementation: no cross-service secret sharing,
 * no Redis-based revocation list, no parse cache. Per-user immediate revocation is enforced
 * by comparing the token {@code iat} against {@code t_deploy_user.token_invalid_before}
 * (see {@code JenkinsTokenInterceptor}), which works across instances sharing the database.
 */
@Slf4j
@Component
public class JwtUtil {

    public static final String CLAIM_CLIENT_TYPE = "clientType";
    public static final String CLAIM_USER_ID = "userId";
    public static final String CLAIM_ACCOUNT = "account";
    public static final String CLAIM_NICKNAME = "nickname";
    public static final String CLAIM_STATUS = "status";

    private final JwtProperties properties;
    private final SecretKey secretKey;

    public JwtUtil(JwtProperties properties) {
        this.properties = properties;
        String secret = properties.getSecret();
        if (secret == null || secret.trim().isEmpty()) {
            throw new IllegalStateException(
                    "JWT secret is not configured. Set dockyard.jwt.secret (or the JWT_SECRET env var) "
                            + "with a random value of at least 32 characters.");
        }
        if (secret.length() < 32) {
            throw new IllegalStateException("JWT secret is too short: HS256 requires at least 32 characters, got "
                    + secret.length());
        }
        this.secretKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * Parse and verify a token.
     *
     * @return the claims, or {@link Optional#empty()} when the token is malformed, tampered or expired
     */
    public Optional<Claims> parseToken(String token) {
        try {
            Claims claims = Jwts.parserBuilder()
                    .setSigningKey(secretKey)
                    .build()
                    .parseClaimsJws(token)
                    .getBody();
            return Optional.of(claims);
        } catch (Exception e) {
            log.warn("Token parse failed: {}", e.getMessage());
            return Optional.empty();
        }
    }

    /** Extract the {@link AuthTokenInfo} carried by the token; null when the token is invalid */
    public AuthTokenInfo getAuthTokenInfoFromToken(String token) {
        return parseToken(token)
                .map(claims -> {
                    String userIdStr = claims.getSubject();
                    Long userId = userIdStr != null && !userIdStr.isBlank() ? Long.parseLong(userIdStr) : null;
                    String clientType = claims.get(CLAIM_CLIENT_TYPE, String.class);
                    String account = claims.get(CLAIM_ACCOUNT, String.class);
                    String nickname = claims.get(CLAIM_NICKNAME, String.class);
                    Integer status = claims.get(CLAIM_STATUS, Integer.class);

                    return AuthTokenInfo.builder()
                            .userId(userId)
                            .account(account)
                            .nickname(nickname)
                            .clientType(clientType)
                            .status(status)
                            .build();
                })
                .orElse(null);
    }

    /** Issue a token for the given identity */
    public String generateToken(AuthTokenInfo authTokenInfo) {
        Date now = new Date();
        Date expiry = new Date(now.getTime() + properties.getExpiration());

        Map<String, Object> claims = new HashMap<>();
        putIfNotNull(claims, CLAIM_CLIENT_TYPE, authTokenInfo.getClientType());
        putIfNotNull(claims, CLAIM_USER_ID, authTokenInfo.getUserId());
        putIfNotNull(claims, CLAIM_ACCOUNT, authTokenInfo.getAccount());
        putIfNotNull(claims, CLAIM_NICKNAME, authTokenInfo.getNickname());
        putIfNotNull(claims, CLAIM_STATUS, authTokenInfo.getStatus());

        return Jwts.builder()
                .setSubject(String.valueOf(authTokenInfo.getUserId()))
                .setIssuedAt(now)
                .setExpiration(expiry)
                .addClaims(claims)
                .signWith(secretKey, SignatureAlgorithm.HS256)
                .compact();
    }

    /** @return true when the claims carry an expiration that has already passed */
    public boolean isTokenExpired(Claims claims) {
        if (claims == null || claims.getExpiration() == null) {
            return true;
        }
        return claims.getExpiration().before(new Date());
    }

    /**
     * Best-effort single-instance hook kept for AuthService call-site stability.
     * Stateless JWTs cannot be revoked server-side without shared state; immediate logout is
     * enforced via {@code token_invalid_before} on the user row.
     */
    public void invalidateToken(String token) {
        log.debug("invalidateToken is a no-op for stateless JWTs; logout is enforced via token_invalid_before");
    }

    private static void putIfNotNull(Map<String, Object> claims, String key, Object value) {
        if (value != null) {
            claims.put(key, value);
        }
    }
}
