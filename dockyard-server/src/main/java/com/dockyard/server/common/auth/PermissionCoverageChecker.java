package com.dockyard.server.common.auth;

import com.dockyard.server.config.JenkinsProperties;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.stereotype.Component;
import org.springframework.util.AntPathMatcher;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Endpoint access-policy coverage check: at startup, walks every business endpoint and
 * requires each to declare one of {@link RequiresPermission} / {@link LoginOnly} /
 * {@link Anonymous}, and cross-checks the anonymous path list against the annotations in
 * both directions.
 * <p>
 * The interceptor itself is already deny-by-default; this check only pulls the problem
 * forward from "runtime 403" to "startup failure", so users never hit it in production.
 * Mode is controlled by {@code dockyard.jenkins.permission-coverage}.
 */
@Slf4j
@Component
public class PermissionCoverageChecker implements InitializingBean {

    private static final String BUSINESS_PACKAGE = "com.dockyard.server.";
    private static final AntPathMatcher MATCHER = new AntPathMatcher();

    private final RequestMappingHandlerMapping handlerMapping;
    private final JenkinsProperties properties;

    /**
     * Actuator registers an extra {@code controllerEndpointHandlerMapping} (also a
     * RequestMappingHandlerMapping), so the primary MVC mapping must be selected explicitly with
     * {@code @Qualifier}; by-type injection would fail with 2 candidate beans.
     */
    public PermissionCoverageChecker(@Qualifier("requestMappingHandlerMapping") RequestMappingHandlerMapping handlerMapping,
                                     JenkinsProperties properties) {
        this.handlerMapping = handlerMapping;
        this.properties = properties;
    }

    @Override
    public void afterPropertiesSet() {
        String mode = properties.getPermissionCoverage();
        if ("off".equalsIgnoreCase(mode)) {
            log.warn("Endpoint access-policy coverage check disabled (dockyard.jenkins.permission-coverage=off)");
            return;
        }

        List<String> problems = new ArrayList<>();
        int annotated = 0;
        int permissionRequired = 0;
        int loginOnly = 0;
        int anonymous = 0;

        for (Map.Entry<RequestMappingInfo, HandlerMethod> entry : handlerMapping.getHandlerMethods().entrySet()) {
            HandlerMethod handler = entry.getValue();
            Class<?> beanType = handler.getBeanType();
            if (!beanType.getName().startsWith(BUSINESS_PACKAGE)) {
                continue;
            }
            List<String> paths = pathsOf(entry.getKey());
            if (paths.isEmpty()) {
                continue;
            }
            // Annotated but not under PermissionInterceptor's addPathPatterns = a bare endpoint
            // that only passed token validation; any logged-in user could call it, so the mapping
            // prefix itself is also a constraint that must be verified
            for (String path : paths) {
                if (!MATCHER.match(SecurityPaths.BUSINESS_PATTERN, path)) {
                    problems.add("Business endpoint is not mapped under " + SecurityPaths.BUSINESS_PATTERN
                            + ", the access-policy interceptor cannot cover it: "
                            + path + " -> " + handler.getShortLogMessage());
                }
            }

            boolean hasPermission = find(handler, RequiresPermission.class) != null;
            boolean hasLoginOnly = find(handler, LoginOnly.class) != null;
            boolean hasAnonymous = find(handler, Anonymous.class) != null;
            int declared = (hasPermission ? 1 : 0) + (hasLoginOnly ? 1 : 0) + (hasAnonymous ? 1 : 0);

            if (declared == 0) {
                problems.add("No access policy declared (one of @RequiresPermission / @LoginOnly / @Anonymous required): "
                        + paths + " -> " + handler.getShortLogMessage());
            } else if (declared > 1) {
                problems.add("Conflicting access policies (only one of the three annotations allowed): "
                        + paths + " -> " + handler.getShortLogMessage());
            } else {
                annotated++;
            }

            if (hasAnonymous) {
                anonymous++;
                if (!anonymousCovered(paths)) {
                    problems.add("@Anonymous endpoint not registered in SecurityPaths.ANONYMOUS_PATTERNS; "
                            + "token validation still applies: " + paths);
                }
            } else {
                if (hasPermission) {
                    permissionRequired++;
                } else if (hasLoginOnly) {
                    loginOnly++;
                }
                if (anonymousCovered(paths)) {
                    problems.add("Path is excluded by the token interceptor but has no @Anonymous; "
                            + "anyone can call it anonymously: " + paths);
                }
            }
        }

        int total = annotated;
        if (problems.isEmpty()) {
            log.info("Endpoint access-policy coverage check passed: {} permission-required, {} login-only, "
                    + "{} anonymous ({} total)",
                    permissionRequired, loginOnly, anonymous, total);
            return;
        }
        String detail = String.join(System.lineSeparator(), problems);
        if ("fail".equalsIgnoreCase(mode)) {
            throw new IllegalStateException("Endpoint access-policy coverage check failed (" + problems.size() + " problem(s)); "
                    + "declare a policy for every endpoint, or temporarily set dockyard.jenkins.permission-coverage=warn: "
                    + System.lineSeparator() + detail);
        }
        log.warn("Endpoint access-policy coverage check found {} problem(s) (warn mode, startup not blocked): {}",
                problems.size(), System.lineSeparator() + detail);
    }

    private List<String> pathsOf(RequestMappingInfo info) {
        List<String> paths = new ArrayList<>();
        if (info.getPathPatternsCondition() != null) {
            paths.addAll(info.getPathPatternsCondition().getPatternValues());
        } else if (info.getPatternsCondition() != null) {
            paths.addAll(info.getPatternsCondition().getPatterns());
        }
        return paths;
    }

    /** All mapped paths fall inside the anonymous list */
    private boolean anonymousCovered(List<String> paths) {
        return paths.stream().allMatch(this::isAnonymousPath);
    }

    private boolean isAnonymousPath(String path) {
        for (String pattern : SecurityPaths.ANONYMOUS_PATTERNS) {
            if (MATCHER.match(pattern, path)) {
                return true;
            }
        }
        return false;
    }

    private <A extends java.lang.annotation.Annotation> A find(HandlerMethod handler, Class<A> type) {
        A annotation = AnnotatedElementUtils.findMergedAnnotation(handler.getMethod(), type);
        if (annotation == null) {
            annotation = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), type);
        }
        return annotation;
    }
}
