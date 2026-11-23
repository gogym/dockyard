package com.dockyard.server.common.auth;

import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Permission check annotation: put on a controller method or class to declare the
 * permission points required for access.
 * <p>
 * Enforced by {@link PermissionInterceptor} after token validation passes; when the current
 * user holds none of the required permission points, 403 is returned. The super admin ('*')
 * always passes.
 */
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface RequiresPermission {

    /**
     * Required permission points; multiple entries are satisfied by any-of
     */
    String[] value();
}
