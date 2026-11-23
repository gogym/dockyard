package com.dockyard.server.interceptor;

import com.dockyard.server.common.auth.AuthConstants;
import com.dockyard.server.common.auth.AuthTokenInfo;
import com.dockyard.server.common.auth.JwtUtil;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.auth.SecurityPaths;
import com.dockyard.server.module.token.service.ApiTokenService;
import com.dockyard.server.module.user.repository.DeployUserRepository;
import com.dockyard.server.domain.entity.DeployUser;
import com.dockyard.server.common.result.Result;
import com.alibaba.fastjson.JSON;
import io.jsonwebtoken.Claims;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.util.UrlPathHelper;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;

/**
 * DockYard deploy platform token interceptor
 * <p>
 * Validates the JWT (or API Token) and populates UserContext.
 * Login endpoints and similar are excluded in AppConfig.
 */
@Slf4j
@Component
public class JenkinsTokenInterceptor implements HandlerInterceptor {

    /** Client type stamped on tokens issued by this service (kept in sync with AuthService) */
    private static final String CLIENT_TYPE_JENKINS = "jenkins";

    /**
     * Self-service endpoint prefix (login session suffices, no permission points). API Tokens
     * must never reach these: a low-scope token could otherwise call the token-issuing
     * endpoints and obtain the owner's full permission set.
     */
    private static final String AUTH_SELF_SERVICE_PREFIX = "/api/auth/";

    private static final UrlPathHelper URL_PATH_HELPER = UrlPathHelper.defaultInstance;

    private static final AntPathMatcher PATH_MATCHER = new AntPathMatcher();

    @Autowired
    private JwtUtil jwtUtil;

    @Autowired
    private ApiTokenService apiTokenService;

    @Autowired
    private DeployUserRepository userRepository;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        String token = extractToken(request);

        if (token == null || token.isEmpty()) {
            sendUnauthorizedResponse(response, "Not logged in or session expired; please log in again");
            return false;
        }

        // Dual-mode auth: dy_ prefix marks an API Token (OpenAPI credential); anything else parses as JWT
        if (ApiTokenService.isApiToken(token)) {
            // The check must use the container-decoded, normalized path: getRequestURI() is the raw
            // encoded string while Spring mapping works on the decoded path, so /api/%61uth/token/create
            // would hit the self-service endpoints and bypass the restriction below
            if (applicationPath(request).startsWith(AUTH_SELF_SERVICE_PREFIX)) {
                sendUnauthorizedResponse(response, "API Tokens are not allowed to access self-service endpoints");
                return false;
            }
            AuthTokenInfo apiInfo = apiTokenService.authenticate(token, request);
            if (apiInfo == null) {
                sendUnauthorizedResponse(response, "API Token is invalid, revoked, or expired");
                return false;
            }
            UserContext.set(apiInfo);
            return true;
        }

        Claims claims = jwtUtil.parseToken(token).orElse(null);
        if (claims == null || jwtUtil.isTokenExpired(claims)) {
            sendUnauthorizedResponse(response, "Session expired; please log in again");
            return false;
        }

        AuthTokenInfo tokenInfo = jwtUtil.getAuthTokenInfoFromToken(token);
        // Only tokens issued by this service are accepted (clientType=jenkins). The signing key
        // may legitimately be shared across services of one deployment, and tokens minted by
        // other components would still pass signature verification - without this check they
        // would enter permission resolution with an unknown userId, surfacing as confusing 403s
        if (!CLIENT_TYPE_JENKINS.equals(tokenInfo.getClientType())) {
            sendUnauthorizedResponse(response, "Invalid login identity; please log in again with a platform account");
            return false;
        }
        // DB users (userId != 0) must still exist and be enabled: old tokens become invalid
        // immediately on user deletion/disable, instead of failing later as a 403 with an empty
        // permission set (which the frontend cannot distinguish from a session problem)
        if (tokenInfo.getUserId() != null && tokenInfo.getUserId() != 0L) {
            DeployUser user = userRepository.selectById(tokenInfo.getUserId());
            if (user == null || user.getStatus() == null || user.getStatus() != 1) {
                sendUnauthorizedResponse(response, "Account does not exist or is disabled; please log in again");
                return false;
            }
            // Immediate invalidation on logout/password change: this service has no Redis, and
            // the revocation hook can only clear in-process caches. The invalidation baseline is
            // therefore stored on the user row and compared against iat; instances sharing the
            // same DB share the same baseline
            if (isIssuedBefore(user.getTokenInvalidBefore(), claims)) {
                sendUnauthorizedResponse(response, "Login session has been invalidated; please log in again");
                return false;
            }
        }
        UserContext.set(tokenInfo);
        return true;
    }

    /**
     * Whether the token was issued before the session-invalidation baseline. Tokens without
     * iat cannot be aged and are treated as expired
     */
    private boolean isIssuedBefore(LocalDateTime invalidBefore, Claims claims) {
        if (invalidBefore == null) {
            return false;
        }
        Date issuedAt = claims.getIssuedAt();
        if (issuedAt == null) {
            return true;
        }
        return issuedAt.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime().isBefore(invalidBefore);
    }

    @Override
    public void afterCompletion(HttpServletRequest request, HttpServletResponse response,
                                Object handler, Exception ex) {
        UserContext.clear();
    }

    /**
     * Extracts the token from the Authorization header; query parameters are only accepted on
     * SSE endpoints - EventSource cannot set custom headers, and query strings end up in access
     * logs and browser history, so widening this to all endpoints would log every credential
     */
    private String extractToken(HttpServletRequest request) {
        String bearerToken = request.getHeader(AuthConstants.HEADER_AUTHORIZATION);
        if (bearerToken != null && bearerToken.startsWith(AuthConstants.BEARER_PREFIX)) {
            return bearerToken.substring(AuthConstants.BEARER_PREFIX_LENGTH);
        }
        if (!isStreamEndpoint(request)) {
            return null;
        }
        return request.getParameter("token");
    }

    private boolean isStreamEndpoint(HttpServletRequest request) {
        if (!"GET".equalsIgnoreCase(request.getMethod())) {
            return false;
        }
        String path = applicationPath(request);
        for (String pattern : SecurityPaths.QUERY_TOKEN_PATTERNS) {
            if (PATH_MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    /** Path relative to the application root, container-decoded, without matrix parameters - the same
     * view Spring uses for mapping and interceptor matching */
    private static String applicationPath(HttpServletRequest request) {
        String path = request.getServletPath();
        return (path == null || path.isEmpty())
                ? URL_PATH_HELPER.getPathWithinApplication(request)
                : path;
    }

    private void sendUnauthorizedResponse(HttpServletResponse response, String message) throws IOException {
        response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        try (PrintWriter writer = response.getWriter()) {
            writer.write(JSON.toJSONString(Result.fail(message)));
            writer.flush();
        }
    }
}
