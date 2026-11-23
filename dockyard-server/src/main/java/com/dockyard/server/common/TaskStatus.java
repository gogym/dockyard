package com.dockyard.server.common;

/**
 * Status value contract for deploy tasks / pipeline steps.
 * <p>
 * Status values are persisted (t_deploy_task.status / t_deploy_task_step.status) and
 * displayed by the web UI; they converge on this constant class, and writing literals
 * directly in business code is forbidden.
 */
public final class TaskStatus {

    /** Waiting to run. */
    public static final String PENDING = "pending";

    /** Running. */
    public static final String RUNNING = "running";

    /** Succeeded. */
    public static final String SUCCESS = "success";

    /** Failed. */
    public static final String FAILED = "failed";

    /** Canceled. */
    public static final String CANCELED = "canceled";

    /** Awaiting manual approval (paused at a gate, not a failure state). */
    public static final String AWAITING_APPROVAL = "awaiting_approval";

    /** Interrupted (the executing instance went offline / lease expired; the unfinished task
     * is converged by startup reconciliation or the watchdog — distinct from a business
     * failure and excluded from the success-rate denominator). */
    public static final String INTERRUPTED = "interrupted";

    /** Step skipped (a previously succeeded step when resuming from a breakpoint). */
    public static final String SKIPPED = "skipped";

    private TaskStatus() {
    }
}
