package com.dockyard.server.common.web;

import lombok.Getter;

/**
 * DockYard deploy platform business error codes (private to this service; the shared
 * ResultCode stays untouched).
 * <p>
 * Encoding rule: 5xxxx five-digit codes, fully isolated from the codes already occupied by
 * the common layer (200/500/900/401) and the 4xxx business codes:
 * <ul>
 *   <li>510xx input &amp; validation</li>
 *   <li>511xx deploy execution (concurrency conflicts / state machine / commands / connectivity)</li>
 *   <li>512xx resources</li>
 *   <li>513xx authentication &amp; authorization (parallel to the HTTP 401/403 interceptor
 *       paths, for business layers to raise explicitly)</li>
 *   <li>519xx fallback</li>
 * </ul>
 * The frontend branches on the code (e.g. 51101 deploy conflict) and must never match on the
 * message text.
 */
@Getter
public enum JenkinsErrorCode {

    /** @Valid / @Validated / request body parse failures; data.errors carries field-level errors */
    VALIDATION_FAILED("51000", "Validation failed"),

    /** Deploy conflict: a task for the same service is already running (deploy/list and group publish buttons rely on this) */
    DEPLOY_CONFLICT("51101", "A deploy task is already running; please try again later"),

    /** Task/object state machine disallows the operation (e.g. "task not awaiting approval") */
    OPERATION_NOT_ALLOWED("51102", "The current state does not allow this operation"),

    /** Command execution failed on the target machine (non-zero exit code from the remote, etc.) */
    COMMAND_EXEC_FAILED("51103", "Command execution failed on the target server"),

    /** Invalid credentials or unreachable target server (SSH connect failure, auth failure) */
    REMOTE_UNREACHABLE("51104", "Invalid credentials or the target server is unreachable"),

    /** Resource not found (user/service/server/task etc.) */
    RESOURCE_NOT_FOUND("51201", "Resource not found"),

    /** Insufficient permissions (raised by business layers; the HTTP interceptor path still returns 403) */
    PERMISSION_DENIED("51301", "Insufficient permissions for this operation"),

    /** Not logged in / session expired (raised by business layers; the HTTP interceptor path still returns 401) */
    NOT_LOGIN("51302", "Not logged in or session expired"),

    /** Fallback system error: the response carries only a generic message + traceId, never the raw exception */
    SYSTEM_ERROR("51999", "Internal error; please try again later or contact the administrator");

    private final String code;
    private final String msg;

    JenkinsErrorCode(String code, String msg) {
        this.code = code;
        this.msg = msg;
    }
}
