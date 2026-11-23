package com.dockyard.server.module.audit.annotation;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Operation audit annotation: placed on write-operation endpoint methods, executed around by
 * {@code AuditLogAspect}; both successful returns and thrown exceptions are written to the audit
 * log (failure records include the exception summary and duration).
 * <p>
 * Target ID / name are resolved reflectively from the request parameters (getId()/getServiceId()/
 * getServerId() and getName()/getAccount()/getUsername()/getHost()/getServiceName()); left empty
 * when unresolvable; complements the manual instrumentation of {@code AuditService.record}.
 * <p>
 * action uses snake_case and must be registered in {@code AuditService.ACTION_CATEGORIES} and the
 * frontend action label map; unregistered actions are still persisted (category falls back to
 * "other") instead of being silently dropped
 */
@Documented
@Target(ElementType.METHOD)
@Retention(RetentionPolicy.RUNTIME)
public @interface AuditLog {

    /**
     * Action identifier (snake_case, see the AuditService.ACTION_CATEGORIES registry)
     */
    String action();

    /**
     * Target type: credential / server / role / user / config etc.
     */
    String targetType();

    /**
     * Detail summary (static text; falls back to the method name when empty)
     */
    String detail() default "";

    /**
     * Failure-only: set true when the success path is already covered by service-layer manual instrumentation (which has the business before/after values); the aspect then only logs on exceptions, avoiding double-writing the same operation
     */
    boolean failureOnly() default false;
}
