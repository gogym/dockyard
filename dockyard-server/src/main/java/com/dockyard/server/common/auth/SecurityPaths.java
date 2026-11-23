package com.dockyard.server.common.auth;

import java.util.List;

/**
 * Access-policy path inventory: anonymous paths and non-business endpoints are declared
 * here in one place, consumed both by {@link com.dockyard.server.config.AppConfig}
 * interceptor registration and by {@link PermissionCoverageChecker} startup validation,
 * so the two configurations cannot drift apart.
 */
public final class SecurityPaths {

    private SecurityPaths() {
    }

    /**
     * Anonymous paths: the token interceptor excludes them, so the matching controller methods
     * must carry {@link Anonymous}; otherwise anyone could call an endpoint that was meant to
     * be authenticated.
     */
    public static final List<String> ANONYMOUS_PATTERNS = List.of(
            "/api/auth/login",
            "/api/auth/captcha/slider",
            "/api/auth/captcha/slider/verify",
            "/api/webhook/**"
    );

    /**
     * Endpoints that do not belong to this service's business API (health, metrics, API docs,
     * error page); they are excluded from permission annotation scanning.
     */
    public static final List<String> NON_BUSINESS_PATTERNS = List.of(
            "/health",
            "/actuator/**",
            "/error",
            "/swagger-ui/**",
            "/swagger-ui.html",
            "/v3/api-docs/**",
            "/swagger-resources/**",
            "/webjars/**"
    );

    /** Business API root path */
    public static final String BUSINESS_PATTERN = "/api/**";

    /**
     * Endpoints that accept credentials via {@code ?token=}: EventSource cannot set custom
     * headers, so only the SSE stream endpoints need this. Every other endpoint accepts only
     * the Authorization header - query strings end up in access logs, Referer headers and
     * browser history.
     */
    public static final List<String> QUERY_TOKEN_PATTERNS = List.of(
            "/api/deploy/task/*/logs/stream",
            "/api/deploy/container-logs/stream"
    );
}
