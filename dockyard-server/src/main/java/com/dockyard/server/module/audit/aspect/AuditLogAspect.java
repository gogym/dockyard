package com.dockyard.server.module.audit.aspect;

import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.audit.service.AuditService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.aspectj.lang.ProceedingJoinPoint;
import org.aspectj.lang.annotation.Around;
import org.aspectj.lang.annotation.Aspect;
import org.springframework.stereotype.Component;

import java.util.Collection;
import java.util.Map;

/**
 * Audit aspect: intercepts interface methods annotated with {@link AuditLog} and writes both successes and
 * failures to the audit log.
 * <p>
 * Uses {@code @Around} to measure business-method duration and catch exceptions: a normal return is recorded
 * as success, a thrown exception as failed with an error summary (only "type: message", no stack trace), and
 * the exception is rethrown as-is — auditing never changes the business result; methods annotated with
 * {@code failureOnly} are only recorded on exceptions, success chains are instrumented at the service layer.
 * The target ID is taken from the generic getId() first, then from the business foreign key matching the
 * targetType (service→getServiceId(), server→getServerId()); the target name is resolved in the order
 * getName()/getAccount()/getUsername()/getHost()/getServiceName(); batch operations append an ID-list summary
 * to the detail; unresolved values are left empty, never guessed.
 * The aspect swallows all of its own recording exceptions (logged at error level): audit failures must not
 * escalate into business failures
 */
@Slf4j
@Aspect
@Component
@RequiredArgsConstructor
public class AuditLogAspect {

    /** Generic primary-key getter (tried first for every target type) */
    private static final String ID_GETTER = "getId";

    /** Target type -&gt; dedicated foreign-key getter: resolved by targetType so a serverId is never recorded as a task ID */
    private static final Map<String, String> TYPE_ID_GETTERS = Map.of(
            "service", "getServiceId",
            "server", "getServerId");

    /** Target-name resolution order: business name first, account and hostname as fallbacks (host covers unsaved SSH direct tests) */
    private static final String[] NAME_GETTERS = {"getName", "getAccount", "getUsername", "getHost", "getServiceName"};

    /** ID-list getter for batch actions */
    private static final String IDS_GETTER = "getIds";

    /** Max length of the failure summary (no stack trace; AuditService truncates again by column width before insert) */
    private static final int ERROR_MAX = 480;

    /** Max number of batch IDs expanded in the detail, to keep the detail column from overflowing */
    private static final int IDS_DISPLAY_MAX = 20;

    private final AuditService auditService;

    @Around("@annotation(auditLog)")
    public Object recordAround(ProceedingJoinPoint joinPoint, AuditLog auditLog) throws Throwable {
        long startNanos = System.nanoTime();
        try {
            Object result = joinPoint.proceed();
            if (!auditLog.failureOnly()) {
                safeRecord(joinPoint, auditLog, elapsedMillis(startNanos), null);
            }
            return result;
        } catch (Throwable e) {
            safeRecord(joinPoint, auditLog, elapsedMillis(startNanos), summarize(e));
            throw e;
        }
    }

    /**
     * Assembles and records the audit entry; catches every exception so an audit failure never affects the API response
     */
    private void safeRecord(ProceedingJoinPoint joinPoint, AuditLog auditLog, long durationMillis, String error) {
        try {
            Object[] args = joinPoint.getArgs();
            auditService.record(auditLog.action(), auditLog.targetType(),
                    firstLong(args, idGetters(auditLog.targetType())), firstString(args, NAME_GETTERS),
                    detail(joinPoint, auditLog),
                    error == null ? AuditService.AuditExtra.ofDuration(durationMillis)
                            : AuditService.AuditExtra.ofFailure(error, durationMillis));
        } catch (Throwable t) {
            log.error("Audit aspect recording failed, action={} targetType={} method={} outcome={}",
                    auditLog.action(), auditLog.targetType(), joinPoint.getSignature().toShortString(),
                    error == null ? "success" : "failed", t);
        }
    }

    /**
     * Detail text: the annotation's static copy (falls back to the method name when blank) + batch ID summary
     */
    private String detail(ProceedingJoinPoint joinPoint, AuditLog auditLog) {
        String base = auditLog.detail().isBlank() ? joinPoint.getSignature().getName() : auditLog.detail();
        String ids = idsSummary(joinPoint.getArgs());
        return ids == null ? base : base + ", " + ids;
    }

    /**
     * Business-method duration in milliseconds
     */
    private long elapsedMillis(long startNanos) {
        return (System.nanoTime() - startNanos) / 1_000_000;
    }

    /**
     * Exception summary: type + message, truncated to column width; stack traces go to logs only, never the audit table
     */
    private String summarize(Throwable e) {
        String message = e.getMessage();
        String summary = e.getClass().getSimpleName()
                + (message == null || message.isBlank() ? "" : ": " + message.trim());
        return summary.length() > ERROR_MAX ? summary.substring(0, ERROR_MAX) : summary;
    }

    /**
     * Target-ID resolution order: the generic primary key first, then the business foreign key matching targetType
     */
    private String[] idGetters(String targetType) {
        String scoped = targetType == null ? null : TYPE_ID_GETTERS.get(targetType);
        return scoped == null ? new String[]{ID_GETTER} : new String[]{ID_GETTER, scoped};
    }

    /**
     * Reflectively invokes the given getter group on the request arguments and returns the first non-null Long (target ID)
     */
    private Long firstLong(Object[] args, String... getters) {
        for (String getter : getters) {
            for (Object arg : args) {
                if (arg == null) {
                    continue;
                }
                try {
                    Object value = arg.getClass().getMethod(getter).invoke(arg);
                    if (value instanceof Long id) {
                        return id;
                    }
                } catch (Exception ignored) {
                    // The argument object has no such getter; try the next one
                }
            }
        }
        return null;
    }

    /**
     * Reflectively invokes the given getter group on the request arguments and returns the first non-blank string (target name)
     */
    private String firstString(Object[] args, String... getters) {
        for (String getter : getters) {
            for (Object arg : args) {
                if (arg == null) {
                    continue;
                }
                try {
                    Object value = arg.getClass().getMethod(getter).invoke(arg);
                    if (value instanceof String name && !name.isBlank()) {
                        return name;
                    }
                } catch (Exception ignored) {
                    // The argument object has no such getter; try the next one
                }
            }
        }
        return null;
    }

    /**
     * Batch-operation ID list summary (e.g. "3 items: 1, 2, 3"); returns null for non-batch arguments
     * <p>
     * Reads the ID collection only, never reflects over other fields — arguments like SSH direct-test
     * parameters carry plaintext credentials
     */
    private String idsSummary(Object[] args) {
        for (Object arg : args) {
            if (arg == null) {
                continue;
            }
            Object value;
            try {
                value = arg.getClass().getMethod(IDS_GETTER).invoke(arg);
            } catch (Exception ignored) {
                continue;
            }
            if (!(value instanceof Collection<?> ids) || ids.isEmpty()) {
                continue;
            }
            StringBuilder sb = new StringBuilder(ids.size() + " items: ");
            int shown = 0;
            for (Object id : ids) {
                if (shown >= IDS_DISPLAY_MAX) {
                    sb.append(" ...");
                    break;
                }
                if (shown > 0) {
                    sb.append(", ");
                }
                sb.append(id);
                shown++;
            }
            return sb.toString();
        }
        return null;
    }
}
