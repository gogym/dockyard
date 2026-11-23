package com.dockyard.server.common.auth;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Anonymous-access annotation: the endpoint is reachable without a login session
 * (login, captcha, git webhook callbacks).
 * <p>
 * Paths of methods carrying this annotation must also appear in
 * {@link SecurityPaths#ANONYMOUS_PATTERNS}, cross-checked in both directions at startup
 * by {@link PermissionCoverageChecker}.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface Anonymous {
}
