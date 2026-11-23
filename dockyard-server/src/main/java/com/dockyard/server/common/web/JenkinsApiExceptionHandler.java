package com.dockyard.server.common.web;

import com.dockyard.server.common.exception.AuthenticationException;
import com.dockyard.server.common.exception.AuthorizationException;
import com.dockyard.server.common.exception.GimException;
import com.dockyard.server.common.exception.IdentityDeniedException;
import com.dockyard.server.common.exception.ResourceNotFoundException;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.trace.TraceContext;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.ConstraintViolationException;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.validation.BindException;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.ResourceAccessException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Local global exception handler of the DockYard deploy platform (the single entry point of
 * the exception-to-response contract).
 * <p>
 * It overrides the mechanism of the shared com.dockyard.server.common.exception.GlobalExceptionHandler:
 * Spring MVC's ExceptionHandlerExceptionResolver walks advices in ascending @Order, and
 * <b>the first advice declaring a matching exception type wins; later advices no longer
 * participate for that exception</b>. The shared advice has no @Order (lowest precedence)
 * while this class is HIGHEST_PRECEDENCE and restricted via basePackages to com.dockyard.server,
 * so every exception of this service's controllers is resolved here first; only when this class
 * has no matching handler does the exception fall back to the shared advice.
 * <p>
 * To eliminate the side effect "this class declares an Exception fallback and swallows the
 * fine-grained semantics of the shared advice", exception types already handled by the shared
 * advice (GimException family / ResourceAccessException) are re-declared here explicitly, with
 * exactly the same status codes and response bodies; the alignment can be locked by contract
 * tests.
 * <p>
 * HTTP status policy: business errors (including validation failures) always respond HTTP 200
 * with a non-200 Result.code, matching the existing frontend convention (the frontend axios
 * success branch builds a ResponseError carrying code/msg/data and can branch on code);
 * non-2xx branches would degrade into AxiosError and lose the code, hence no 400. Authentication
 * and authorization stay 401/403 (consistent with JenkinsTokenInterceptor / PermissionInterceptor).
 */
@Slf4j
@RestControllerAdvice(basePackages = "com.dockyard.server")
@Order(Ordered.HIGHEST_PRECEDENCE)
public class JenkinsApiExceptionHandler {

    // ==================== Structured business exceptions (the target shape) ====================

    @ExceptionHandler(JenkinsBizException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Object> handleJenkinsBizException(JenkinsBizException e) {
        log.warn("Business exception code={} message={}", e.getErrorCode().getCode(), e.getMessage());
        Result<Object> result = Result.fail(e.getErrorCode().getCode(), e.getMessage());
        if (e.getData() != null) {
            result.setData(e.getData());
        }
        return result;
    }

    // ==================== Validation failures: code + field-level error list (in data) ====================
    // data instead of msg: msg stays a single readable line for frontend toasts; field-level
    // errors are structured data placed in data.errors so forms can highlight per field without
    // polluting the human-readable msg text.

    @ExceptionHandler({MethodArgumentNotValidException.class, BindException.class})
    @ResponseStatus(HttpStatus.OK)
    public Result<Object> handleBindException(BindException e) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (FieldError fieldError : e.getBindingResult().getFieldErrors()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("field", fieldError.getField());
            item.put("message", fieldError.getDefaultMessage());
            errors.add(item);
        }
        return validationFailed(errors);
    }

    @ExceptionHandler(ConstraintViolationException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Object> handleConstraintViolation(ConstraintViolationException e) {
        List<Map<String, String>> errors = new ArrayList<>();
        for (ConstraintViolation<?> violation : e.getConstraintViolations()) {
            Map<String, String> item = new LinkedHashMap<>();
            item.put("field", String.valueOf(violation.getPropertyPath()));
            item.put("message", violation.getMessage());
            errors.add(item);
        }
        return validationFailed(errors);
    }

    /** Missing body / invalid JSON / parameter type mismatch: classified as a validation failure; the raw Jackson/Spring message is never returned */
    @ExceptionHandler({HttpMessageNotReadableException.class,
            MissingServletRequestParameterException.class,
            MethodArgumentTypeMismatchException.class})
    @ResponseStatus(HttpStatus.OK)
    public Result<Object> handleBadRequest(Exception e) {
        log.warn("Request parameter parsing failed: {}", e.getMessage());
        return Result.fail(JenkinsErrorCode.VALIDATION_FAILED.getCode(), "Missing request body or invalid parameter format");
    }

    // ==================== Legacy IAE/ISE: mapped to business codes by message semantics ====================
    // IllegalArgumentException / IllegalStateException not yet migrated in service layers are
    // caught here instead of surfacing as HTTP 500 + raw exception semantics; see the method
    // javadoc for the classify keyword rules.

    @ExceptionHandler(IllegalArgumentException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Object> handleIllegalArgument(IllegalArgumentException e) {
        JenkinsErrorCode code = classifyLegacy(e.getMessage(), JenkinsErrorCode.VALIDATION_FAILED);
        log.warn("Business error (legacy IAE mapping) code={} message={}", code.getCode(), e.getMessage());
        return Result.fail(code.getCode(), e.getMessage() != null ? e.getMessage() : code.getMsg());
    }

    @ExceptionHandler(IllegalStateException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Object> handleIllegalState(IllegalStateException e) {
        JenkinsErrorCode code = classifyLegacy(e.getMessage(), JenkinsErrorCode.OPERATION_NOT_ALLOWED);
        log.warn("Business error (legacy ISE mapping) code={} message={}", code.getCode(), e.getMessage());
        return Result.fail(code.getCode(), e.getMessage() != null ? e.getMessage() : code.getMsg());
    }

    /**
     * Keyword classification from legacy business message to error code (this method will be
     * retired together with the legacy throw sites after migration). Match order is priority;
     * defaultCode is decided by the exception type (IAE → validation failure, ISE → operation
     * not allowed). The "execution failed" branch must stay ahead of "permission denied":
     * actionable command-failure messages mention both and are classified as command failures.
     */
    private static JenkinsErrorCode classifyLegacy(String message, JenkinsErrorCode defaultCode) {
        if (message == null || message.isBlank()) {
            return defaultCode;
        }
        if (message.contains("already has a deploy task running") || message.contains("publish already in progress")
                || message.contains("is publishing")) {
            return JenkinsErrorCode.DEPLOY_CONFLICT;
        }
        if (message.contains("unreachable") || message.contains("cannot connect") || message.contains("connection failed")
                || message.contains("connection timed out") || message.contains("authentication failed")) {
            return JenkinsErrorCode.REMOTE_UNREACHABLE;
        }
        if (message.contains("execution failed") || message.contains("command failed")
                || message.contains("build failed") || message.contains("push failed")) {
            return JenkinsErrorCode.COMMAND_EXEC_FAILED;
        }
        if (message.contains("insufficient permissions") || message.contains("permission denied") || message.contains("access denied")) {
            return JenkinsErrorCode.PERMISSION_DENIED;
        }
        if (message.contains("not logged in") || message.contains("session expired") || message.contains("log in again")) {
            return JenkinsErrorCode.NOT_LOGIN;
        }
        if (message.contains("not found")) {
            return JenkinsErrorCode.RESOURCE_NOT_FOUND;
        }
        return defaultCode;
    }

    // ==================== Explicit re-declarations aligned with the shared advice ====================

    @ExceptionHandler(AuthenticationException.class)
    @ResponseStatus(HttpStatus.UNAUTHORIZED)
    public Result<Void> handleAuthenticationException(AuthenticationException e) {
        log.warn("Authentication exception code={} message={}", e.getCode(), e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler({AuthorizationException.class, IdentityDeniedException.class})
    @ResponseStatus(HttpStatus.FORBIDDEN)
    public Result<Void> handleAuthorizationException(GimException e) {
        log.warn("Authorization exception code={} message={}", e.getCode(), e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(ResourceNotFoundException.class)
    @ResponseStatus(HttpStatus.NOT_FOUND)
    public Result<Void> handleResourceNotFound(ResourceNotFoundException e) {
        log.warn("Resource not found code={} message={}", e.getCode(), e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(GimException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleGimException(GimException e) {
        log.warn("Business exception code={} message={}", e.getCode(), e.getMessage());
        return Result.fail(e.getCode(), e.getMessage());
    }

    @ExceptionHandler(ResourceAccessException.class)
    @ResponseStatus(HttpStatus.OK)
    public Result<Void> handleResourceAccessException(ResourceAccessException e) {
        log.error("Upstream service unreachable: {}", e.getMessage());
        return Result.fail("503", "Upstream service unavailable; please try again later");
    }

    // ==================== Fallback: full stack stays in logs; the response carries only a generic message + traceId ====================

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Result<Object>> handleException(Exception e) {
        String traceId = currentTraceId();
        log.error("Unhandled exception traceId={} type={} message={}", traceId,
                e.getClass().getName(), e.getMessage(), e);
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("traceId", traceId);
        Result<Object> body = Result.<Object>fail(JenkinsErrorCode.SYSTEM_ERROR.getCode(),
                        JenkinsErrorCode.SYSTEM_ERROR.getMsg() + " (traceId: " + traceId + ")")
                .data(data);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body(body);
    }

    /**
     * The traceId is written into MDC by TraceContext's TraceIdFilter (same key "traceId");
     * this service no longer relies on the platform auto-log starter. In non-HTTP contexts
     * (async-thread fallbacks, tests invoking the advice directly) MDC is empty, so a fresh
     * id is generated here.
     */
    private static String currentTraceId() {
        String traceId = TraceContext.getTraceId();
        return traceId != null ? traceId : UUID.randomUUID().toString().replace("-", "");
    }

    private static Result<Object> validationFailed(List<Map<String, String>> errors) {
        String msg = errors.isEmpty()
                ? JenkinsErrorCode.VALIDATION_FAILED.getMsg()
                : errors.get(0).get("message")
                  + (errors.size() > 1 ? " (and " + errors.size() + " validation issues in total)" : "");
        Map<String, Object> data = new LinkedHashMap<>();
        data.put("errors", errors);
        Result<Object> result = Result.fail(JenkinsErrorCode.VALIDATION_FAILED.getCode(), msg);
        result.setData(data);
        return result;
    }
}
