package com.dockyard.server.config;

import com.dockyard.server.common.auth.PermissionInterceptor;
import com.dockyard.server.common.auth.SecurityPaths;
import com.dockyard.server.interceptor.JenkinsTokenInterceptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.ArrayList;
import java.util.List;

/**
 * Web MVC configuration - registers the token interceptor and the access-policy interceptor.
 * <p>
 * Anonymous paths come from {@link SecurityPaths#ANONYMOUS_PATTERNS}; that list and the
 * {@code @Anonymous} annotations on endpoints are cross-checked in both directions by
 * PermissionCoverageChecker, so a newly exposed endpoint can no longer be missed.
 */
@Configuration
public class AppConfig implements WebMvcConfigurer {

    @Autowired
    private JenkinsTokenInterceptor jenkinsTokenInterceptor;

    @Autowired
    private PermissionInterceptor permissionInterceptor;

    @Override
    public void addInterceptors(InterceptorRegistry registry) {
        List<String> unauthenticated = new ArrayList<>(SecurityPaths.ANONYMOUS_PATTERNS);
        unauthenticated.addAll(SecurityPaths.NON_BUSINESS_PATTERNS);

        registry.addInterceptor(jenkinsTokenInterceptor)
                .addPathPatterns("/**")
                .excludePathPatterns(unauthenticated)
                .order(0);

        // Access-policy interceptor: runs after the token interceptor (order=0),
        // where UserContext is already populated.
        // auth/** and webhook/** are NOT excluded: those paths declare their own policy
        // via annotations on the endpoints; undeclared means denied.
        registry.addInterceptor(permissionInterceptor)
                .addPathPatterns(SecurityPaths.BUSINESS_PATTERN)
                .order(1);
    }
}
