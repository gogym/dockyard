package com.dockyard.server.common.auth;

import com.alibaba.fastjson.JSON;
import com.dockyard.server.common.result.ResultCode;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.module.token.service.ApiTokenService;
import com.dockyard.server.module.user.service.PermissionService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;

import java.io.IOException;
import java.io.PrintWriter;
import java.nio.charset.StandardCharsets;

/**
 * Access-policy interceptor: after token validation passes, decides access by the policy
 * declared on the endpoint.
 * <p>
 * Exactly one policy (method-level wins, then class-level):
 * <ul>
 *   <li>{@link Anonymous}: no auth; the path must also be in {@link SecurityPaths#ANONYMOUS_PATTERNS}</li>
 *   <li>{@link LoginOnly}: login session only, for self-service endpoints</li>
 *   <li>{@link RequiresPermission}: any one of the given permission points required</li>
 * </ul>
 * Endpoints without a declared policy are always denied (deny-by-default): a new controller
 * that forgets the annotation does not silently become "login is enough" - it gets a 403 on
 * the spot, and {@link PermissionCoverageChecker} surfaces it at startup.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class PermissionInterceptor implements HandlerInterceptor {

    private final PermissionService permissionService;

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) throws Exception {
        if (!(handler instanceof HandlerMethod handlerMethod)) {
            // Static-resource fallback handlers (ResourceHttpRequestHandler) also land under /api/**.
            // Letting them through would open a path that skips policy checks; no public resources exist here
            log.warn("Non-controller endpoint rejected by access policy: {} {}",
                    request.getMethod(), request.getRequestURI());
            deny(response, "Invalid access path");
            return false;
        }
        if (isAnonymous(handlerMethod)) {
            return true;
        }

        if (UserContext.getUserId() == null) {
            send(response, HttpServletResponse.SC_UNAUTHORIZED,
                    ResultCode.TOKEN_INVALID.getCode(), "Not logged in or session expired; please log in again");
            return false;
        }

        String[] required = requiredPermissions(handlerMethod);
        if (required == null) {
            // Self-service endpoint: no permission points required
            return true;
        }
        if (required.length == 0) {
            log.error("Endpoint declares no access policy (missing @RequiresPermission/@LoginOnly/@Anonymous); access denied: {} {}",
                    request.getMethod(), request.getRequestURI());
            deny(response, "Endpoint declares no access policy; access denied");
            return false;
        }

        // API Token requests: only permissions within the token's granted scope apply
        // (user roles are not merged in)
        @SuppressWarnings("unchecked")
        java.util.Set<String> apiScope =
                (java.util.Set<String>) request.getAttribute(ApiTokenService.SCOPE_ATTR);
        if (apiScope != null) {
            for (String req : required) {
                if (apiScope.contains(req)) {
                    return true;
                }
            }
            log.warn("API Token lacks required permissions; access denied account={} required={} uri={}",
                    UserContext.getAccount(), String.join(",", required), request.getRequestURI());
            deny(response, "API Token lacks required permissions: missing " + String.join(",", required));
            return false;
        }

        Long userId = UserContext.getUserId();
        PermissionService.AuthInfo info = permissionService.resolve(userId);
        for (String req : required) {
            if (info.hasPermission(req)) {
                return true;
            }
        }
        log.warn("Insufficient permissions; access denied userId={} account={} required={} uri={}",
                userId, UserContext.getAccount(), String.join(",", required), request.getRequestURI());
        deny(response, "Insufficient permissions for this operation");
        return false;
    }

    private boolean isAnonymous(HandlerMethod handlerMethod) {
        return findAnnotation(handlerMethod, Anonymous.class) != null;
    }

    /**
     * @return null means login-only; an empty array means an invalid policy declaration;
     * otherwise the required permission points
     */
    private String[] requiredPermissions(HandlerMethod handlerMethod) {
        RequiresPermission annotation = findAnnotation(handlerMethod, RequiresPermission.class);
        if (annotation != null) {
            return annotation.value();
        }
        if (findAnnotation(handlerMethod, LoginOnly.class) != null) {
            return null;
        }
        return new String[0];
    }

    private <A extends java.lang.annotation.Annotation> A findAnnotation(HandlerMethod handlerMethod, Class<A> type) {
        A annotation = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getMethod(), type);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(handlerMethod.getBeanType(), type);
        }
        return annotation;
    }

    private void deny(HttpServletResponse response, String message) throws IOException {
        send(response, HttpServletResponse.SC_FORBIDDEN, ResultCode.UNAUTHORIZED.getCode(), message);
    }

    private void send(HttpServletResponse response, int status, String code, String message) throws IOException {
        response.setStatus(status);
        response.setContentType(MediaType.APPLICATION_JSON_VALUE);
        response.setCharacterEncoding(StandardCharsets.UTF_8.name());
        try (PrintWriter writer = response.getWriter()) {
            writer.write(JSON.toJSONString(Result.fail(code, message)));
            writer.flush();
        }
    }
}
