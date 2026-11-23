package com.dockyard.server.common.auth;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Self-service annotation: only a login session is required, no permission point
 * (own profile, changing one's own password, logout, etc.).
 * <p>
 * Mutually exclusive with {@link RequiresPermission} and {@link Anonymous}; every endpoint
 * must carry exactly one of the three, and {@link PermissionInterceptor} denies endpoints
 * that declare no policy at all.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface LoginOnly {
}
