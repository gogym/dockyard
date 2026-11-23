package com.dockyard.server.module.deploy.flow;

import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.deploy.repository.DeployTaskStepRepository;
import com.dockyard.server.module.deploy.step.StepContext;
import com.dockyard.server.module.deploy.step.StepExecutor;
import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.domain.entity.DeployTaskStep;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import com.dockyard.server.domain.dto.resp.TaskStepResp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Function;
import java.util.stream.Collectors;
import com.dockyard.server.common.TaskStatus;

/**
 * Pipeline executor: runs step definitions in order
 * <p>
 * Per step: persist running → push step event over SSE → execute → persist success/failed → push step event;
 * on any step failure the remaining steps are marked skipped and an exception is thrown to end the task
 * <p>
 * Step-level timeout and retry: when timeoutSeconds expires a watchdog interrupts the executing thread and
 * aborts the command channel (kill the local process / drop the SSH session); that attempt counts as a failure.
 * On failure with retryCount > 0, retry after retryIntervalSeconds; manual cancellation never retries
 */
@Slf4j
@Component
public class PipelineFlow {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeployTaskStepRepository stepRepository;
    private final LogStreamService logStreamService;
    private final Map<String, StepExecutor> executors;

    public PipelineFlow(DeployTaskStepRepository stepRepository,
                        LogStreamService logStreamService,
                        List<StepExecutor> executorList) {
        this.stepRepository = stepRepository;
        this.logStreamService = logStreamService;
        this.executors = executorList.stream()
                .collect(Collectors.toMap(StepExecutor::type, Function.identity()));
    }

    /**
     * Runs all steps in order
     *
     * @throws Exception when any step fails (remaining steps already marked skipped)
     */
    public void run(StepContext ctx, List<PipelineStepDef> steps, TaskLogSink sink) throws Exception {
        run(ctx, steps, sink, null, null);
    }

    /**
     * Runs steps in order with resume support: steps in skipSuccessStepNos are recorded as success and skipped
     *
     * @param skipSuccessStepNos step numbers that already succeeded in the original task (null/empty = run all)
     * @throws Exception when any step fails (remaining steps already marked skipped)
     */
    public void run(StepContext ctx, List<PipelineStepDef> steps, TaskLogSink sink,
                    Set<Integer> skipSuccessStepNos) throws Exception {
        run(ctx, steps, sink, skipSuccessStepNos, null);
    }

    /**
     * Runs steps in order with resume support, gate approval, and parallel groups
     * <p>
     * Parallel groups: consecutive steps sharing the same parallelGroup run concurrently (max 4), and the
     * pipeline continues once all of them finish
     *
     * @param skipSuccessStepNos step numbers that already succeeded in the original task (null/empty = run all)
     * @param approvedGates      gate step numbers already approved (gates hit again no longer pause)
     * @throws Exception when any step fails (remaining steps already marked skipped);
     *                   running a manualConfirm step without approval throws {@link StepGateException},
     *                   which the engine turns into a paused task (awaiting_approval)
     */
    public void run(StepContext ctx, List<PipelineStepDef> steps, TaskLogSink sink,
                    Set<Integer> skipSuccessStepNos, Set<Integer> approvedGates) throws Exception {
        Long taskId = ctx.task().getId();
        int total = steps.size();
        int i = 0;
        while (i < total) {
            PipelineStepDef def = steps.get(i);
            int stepNo = i + 1;

            if (skipSuccessStepNos != null && skipSuccessStepNos.contains(stepNo)) {
                markSkippedSuccess(taskId, def, stepNo, total, sink);
                i++;
                continue;
            }

            // Manual confirmation gate: pause the task when not yet approved (engine sets awaiting_approval;
            // after approval the task resumes from this point)
            if (isGatePending(def, stepNo, approvedGates)) {
                sink.append(">>> Step[" + stepNo + "] " + def.getName()
                        + " has a manual confirmation gate; task paused, awaiting approval to continue");
                throw new StepGateException(stepNo);
            }

            // Execution condition: record skipped when not satisfied
            if (isConditionSkipped(def, ctx)) {
                markConditionSkipped(taskId, def, stepNo, total, sink);
                i++;
                continue;
            }

            // Parallel group: collect consecutive steps with the same group number (including this one),
            // judge them uniformly, then run them concurrently
            Integer groupNo = def.getParallelGroup();
            if (groupNo != null && groupNo > 0) {
                List<Integer> groupIndexes = new ArrayList<>();
                groupIndexes.add(i);
                int j = i + 1;
                while (j < total) {
                    Integer g = steps.get(j).getParallelGroup();
                    if (g == null || !g.equals(groupNo)) {
                        break;
                    }
                    groupIndexes.add(j);
                    j++;
                }
                runParallelGroup(ctx, steps, groupIndexes, total, sink, skipSuccessStepNos, approvedGates);
                i = j;
                continue;
            }

            try {
                runSingleStep(ctx, def, stepNo, total, sink);
            } catch (StepGateException e) {
                // Gate pause: the task resumes after approval, so remaining steps must not be pre-marked skipped
                throw e;
            } catch (Throwable t) {
                skipRemaining(taskId, steps, i + 1);
                rethrowFailure(t, stepNo);
            }
            i++;
        }
    }

    /** Whether a manual confirmation gate exists that has not been approved */
    private boolean isGatePending(PipelineStepDef def, int stepNo, Set<Integer> approvedGates) {
        return Boolean.TRUE.equals(def.getManualConfirm())
                && (approvedGates == null || !approvedGates.contains(stepNo));
    }

    /** Whether the execution condition is unsatisfied (blank condition counts as satisfied) */
    private boolean isConditionSkipped(PipelineStepDef def, StepContext ctx) {
        return def.getCondition() != null && !def.getCondition().isBlank()
                && !StepConditionEvaluator.matches(def.getCondition(), ctx);
    }

    /** Records a step skipped because it already succeeded in the original task */
    private void markSkippedSuccess(Long taskId, PipelineStepDef def, int stepNo, int total, TaskLogSink sink) {
        sink.beginStep(stepNo);
        sink.append("===== [" + stepNo + "/" + total + "] " + def.getName() + " (" + def.getType() + ")=====");
        sink.append(">>> Skipped (already succeeded in the original task)");
        sink.endStep();
        DeployTaskStep record = new DeployTaskStep();
        record.setTaskId(taskId);
        record.setStepNo(stepNo);
        record.setName(def.getName());
        record.setType(def.getType());
        record.setStatus(TaskStatus.SUCCESS);
        record.setStartTime(LocalDateTime.now());
        record.setEndTime(LocalDateTime.now());
        stepRepository.insert(record);
        broadcast(record);
    }

    /** Records a step skipped because its execution condition was unsatisfied */
    private void markConditionSkipped(Long taskId, PipelineStepDef def, int stepNo, int total, TaskLogSink sink) {
        DeployTaskStep skipped = new DeployTaskStep();
        skipped.setTaskId(taskId);
        skipped.setStepNo(stepNo);
        skipped.setName(def.getName());
        skipped.setType(def.getType());
        skipped.setStatus(TaskStatus.SKIPPED);
        skipped.setErrorMsg("Condition not satisfied: " + def.getCondition());
        skipped.setStartTime(LocalDateTime.now());
        skipped.setEndTime(LocalDateTime.now());
        stepRepository.insert(skipped);
        sink.beginStep(stepNo);
        sink.append("===== [" + stepNo + "/" + total + "] " + def.getName()
                + " (" + def.getType() + ")=====");
        sink.append(">>> Condition not satisfied (" + def.getCondition() + "), skipping");
        sink.endStep();
        broadcast(skipped);
    }

    /**
     * Runs a single step (persist running → log header → execute with timeout/retry → persist the result);
     * on failure rethrows unless continue-on-error is enabled, in which case it logs and returns normally
     */
    private void runSingleStep(StepContext ctx, PipelineStepDef def, int stepNo, int total,
                               TaskLogSink sink) throws Exception {
        Long taskId = ctx.task().getId();
        DeployTaskStep record = new DeployTaskStep();
        record.setTaskId(taskId);
        record.setStepNo(stepNo);
        record.setName(def.getName());
        record.setType(def.getType());
        record.setStatus(TaskStatus.RUNNING);
        record.setStartTime(LocalDateTime.now());
        stepRepository.insert(record);

        sink.beginStep(stepNo);
        record.setLogStartLine(sink.currentLineNo() + 1);
        sink.append("===== [" + stepNo + "/" + total + "] " + def.getName() + " (" + def.getType() + ")=====");
        broadcast(record);

        try {
            StepExecutor executor = executors.get(def.getType());
            if (executor == null) {
                throw new IllegalArgumentException("No executor registered for step type: " + def.getType());
            }
            executeWithRetry(ctx, def, executor, sink, stepNo);
            record.setStatus(TaskStatus.SUCCESS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            record.setStatus(TaskStatus.FAILED);
            record.setErrorMsg("Step was manually canceled");
            finish(record, sink);
            throw e;
        } catch (Exception e) {
            if (!failAndTolerate(def, stepNo, record, sink, e)) {
                throw e;
            }
            return;
        } catch (Error e) {
            // Errors (OOM, NoClassDefFoundError, ...) bypass the Exception branch: without finalizing here
            // the step record would stay running forever, leaving the front end without the step status or
            // the failure root cause after the task fails
            if (!failAndTolerate(def, stepNo, record, sink, e)) {
                throw e;
            }
            return;
        }
        finish(record, sink);
    }

    /**
     * Failure finalization: persists FAILED and the error summary; with continue-on-error enabled, logs and
     * returns true (caller keeps going), otherwise returns false (caller rethrows as-is)
     */
    private boolean failAndTolerate(PipelineStepDef def, int stepNo, DeployTaskStep record,
                                    TaskLogSink sink, Throwable e) {
        String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
        record.setStatus(TaskStatus.FAILED);
        record.setErrorMsg(msg.length() > 1000 ? msg.substring(0, 1000) : msg);
        finish(record, sink);
        if (!Boolean.TRUE.equals(def.getContinueOnError())) {
            return false;
        }
        // Continue-on-error: keep running subsequent steps after logging the failure; the final task
        // status is decided by those later steps
        sink.append(">>> Step[" + stepNo + "] has continue-on-error enabled, moving on to the next step");
        return true;
    }

    /**
     * Runs a parallel group concurrently: after per-step skip/gate/condition checks, pending steps run in
     * parallel (max 4); once all finish, failures are handled in declaration order — tolerated failures were
     * already recorded and execution continues, otherwise remaining steps are skipped and the first failure is rethrown
     */
    private void runParallelGroup(StepContext ctx, List<PipelineStepDef> steps, List<Integer> indexes,
                                  int total, TaskLogSink sink, Set<Integer> skipSuccessStepNos,
                                  Set<Integer> approvedGates) throws Exception {
        Long taskId = ctx.task().getId();
        List<Integer> toRun = new ArrayList<>();
        for (int idx : indexes) {
            int stepNo = idx + 1;
            PipelineStepDef def = steps.get(idx);
            if (skipSuccessStepNos != null && skipSuccessStepNos.contains(stepNo)) {
                markSkippedSuccess(taskId, def, stepNo, total, sink);
            } else if (isGatePending(def, stepNo, approvedGates)) {
                sink.append(">>> Step[" + stepNo + "] " + def.getName()
                        + " has a manual confirmation gate; task paused, awaiting approval to continue");
                throw new StepGateException(stepNo);
            } else if (isConditionSkipped(def, ctx)) {
                markConditionSkipped(taskId, def, stepNo, total, sink);
            } else {
                toRun.add(idx);
            }
        }
        if (toRun.isEmpty()) {
            return;
        }
        if (toRun.size() == 1) {
            // Only one step left to run in the group: no thread pool needed, but the finalization scope must
            // still cover every step after this one (the multi-step branch handles it below; going straight
            // into runSingleStep here would leave the remaining steps un-marked as skipped)
            int idx = toRun.get(0);
            try {
                runSingleStep(ctx, steps.get(idx), idx + 1, total, sink);
            } catch (Throwable t) {
                skipRemaining(taskId, steps, idx + 1);
                rethrowFailure(t, idx + 1);
            }
            return;
        }
        sink.append(">>> Parallel group starting: steps "
                + toRun.stream().map(idx -> String.valueOf(idx + 1)).collect(Collectors.joining(", "))
                + " (" + toRun.size() + " steps running concurrently)");
        ExecutorService pool = Executors.newFixedThreadPool(Math.min(toRun.size(), 4), r -> {
            Thread thread = new Thread(r, "deploy-parallel-" + taskId);
            thread.setDaemon(true);
            return thread;
        });
        Map<Integer, Throwable> failures = new ConcurrentHashMap<>();
        List<Future<?>> futures = new ArrayList<>();
        try {
            for (int idx : toRun) {
                futures.add(pool.submit(() -> {
                    try {
                        runSingleStep(ctx, steps.get(idx), idx + 1, total, sink);
                    } catch (Throwable t) {
                        // A Throwable inside the task body never surfaces through get() automatically (Errors
                        // are swallowed silently by Future, making the crashed step look like it never ran),
                        // so it must be collected right here
                        failures.put(idx, t);
                    }
                }));
            }
            // Wait for completion one by one; cancel every parallel task when the main thread is interrupted
            // (manual cancellation / task watchdog)
            for (Future<?> future : futures) {
                try {
                    future.get();
                } catch (InterruptedException e) {
                    futures.forEach(f -> f.cancel(true));
                    throw e;
                }
            }
        } finally {
            pool.shutdownNow();
        }
        // Failure handling: runSingleStep already absorbed the tolerated branches; everything left here is a
        // non-tolerated failure, rethrow the first one in declaration order
        for (int idx : toRun) {
            Throwable e = failures.get(idx);
            if (e == null) {
                continue;
            }
            if (e instanceof InterruptedException) {
                Thread.currentThread().interrupt();
                throw new InterruptedException("Task was manually canceled");
            }
            skipRemaining(taskId, steps, idx + 1);
            rethrowFailure(e, idx + 1);
        }
    }

    /**
     * Rethrows a step failure: Exceptions are rethrown as-is to preserve the type (timeout and gate checks
     * depend on it); Errors cannot be thrown directly (methods here only declare throws Exception), so they
     * are wrapped in a layer that keeps the cause
     */
    private static void rethrowFailure(Throwable t, int stepNo) throws Exception {
        if (t instanceof Exception e) {
            throw e;
        }
        throw new IllegalStateException("Step[" + stepNo + "] terminated abnormally: " + t, t);
    }

    /**
     * Runs a single step with step-level timeout and failure retry
     * <ul>
     *   <li>When timeoutSeconds > 0, a timeout watchdog starts: on expiry it interrupts the executing thread
     *       and aborts the command channel; that attempt counts as a failure via {@link StepTimeoutException}</li>
     *   <li>On failure with retryCount > 0, retry after retryIntervalSeconds (timeouts count as failures too);
     *       manual cancellation ({@link InterruptedException}) never retries and rethrows immediately</li>
     * </ul>
     * Status/error messages are not persisted here: failures during retries only go to the log, and the
     * final result is persisted by run() in one place
     */
    private void executeWithRetry(StepContext ctx, PipelineStepDef def, StepExecutor executor,
                                  TaskLogSink sink, int stepNo) throws Exception {
        Integer retryCount = def.getRetryCount();
        int maxAttempts = 1 + (retryCount == null ? 0 : Math.max(0, retryCount));
        int intervalSeconds = def.getRetryIntervalSeconds() == null ? 10 : def.getRetryIntervalSeconds();
        for (int attempt = 1; ; attempt++) {
            try {
                runAttempt(ctx, def, executor, sink, stepNo);
                return;
            } catch (InterruptedException e) {
                // Manual cancellation: no retry
                throw e;
            } catch (Exception e) {
                if (attempt >= maxAttempts) {
                    throw e;
                }
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                sink.append(">>> Step[" + stepNo + "] attempt " + attempt + "/" + maxAttempts
                        + (e instanceof StepTimeoutException ? " timed out" : " failed (" + msg + ")")
                        + ", retrying in " + intervalSeconds + " seconds");
            }
            TimeUnit.SECONDS.sleep(intervalSeconds);
        }
    }

    /**
     * Runs one attempt: when timeoutSeconds > 0, a watchdog thread starts and on expiry sets the flag,
     * interrupts the executing thread, and aborts the command (thread interruption is ineffective while
     * blocked on stream reads; the process must be killed or the session dropped to break the block)
     */
    private void runAttempt(StepContext ctx, PipelineStepDef def, StepExecutor executor,
                            TaskLogSink sink, int stepNo) throws Exception {
        Integer timeoutSeconds = def.getTimeoutSeconds();
        Thread watchdog = null;
        AtomicBoolean timedOut = new AtomicBoolean(false);
        if (timeoutSeconds != null && timeoutSeconds > 0) {
            long taskId = ctx.task().getId();
            Thread worker = Thread.currentThread();
            watchdog = new Thread(() -> {
                try {
                    TimeUnit.SECONDS.sleep(timeoutSeconds);
                } catch (InterruptedException ignored) {
                    return; // Attempt finished normally; watchdog canceled
                }
                timedOut.set(true);
                log.warn("Step timed out taskId={} stepNo={} ({}s), interrupting execution", taskId, stepNo, timeoutSeconds);
                worker.interrupt();
                abortRunners(ctx, worker);
            }, "step-timeout-" + taskId + "-" + stepNo);
            watchdog.setDaemon(true);
            watchdog.start();
        }
        try {
            executor.execute(ctx, def, sink);
        } catch (Exception e) {
            if (timedOut.get()) {
                // Exceptions raised by the timeout (including interruption) become a timeout failure uniformly, retryable
                throw new StepTimeoutException("Step timed out (" + timeoutSeconds + "s, command aborted)");
            }
            throw e;
        } finally {
            if (watchdog != null) {
                watchdog.interrupt();
            }
        }
        if (timedOut.get()) {
            // The command happened to exit right after the timeout: still treat it as a timeout, do not trust the result
            throw new StepTimeoutException("Step timed out (" + timeoutSeconds + "s, command aborted)");
        }
    }

    /**
     * Aborts the commands this step is running (kill the local child process, drop the SSH channel), idempotent.
     * Locating is by executing thread: parallel groups share the same executor instances, so aborting blindly
     * would kill the commands of other in-flight steps in the same group and make them misreport failure as
     * "connection closed". Which channel a step actually uses is up to the executor, so try all three; when
     * the thread holds no precisely-targetable handle (SFTP, binary pipe), the executor falls back internally
     * to a full abort
     */
    private void abortRunners(StepContext ctx, Thread worker) {
        for (CommandRunner runner : new CommandRunner[]{ctx.localRunner(), ctx.buildRunner(), ctx.remoteRunner()}) {
            if (runner == null) {
                continue;
            }
            try {
                runner.abort(worker);
            } catch (Exception e) {
                log.debug("Failed to abort command channel: {}", e.getMessage());
            }
        }
    }

    /**
     * Step finalization: records the end line, persists, pushes over SSE, and releases the log step ownership
     */
    private void finish(DeployTaskStep record, TaskLogSink sink) {
        record.setEndTime(LocalDateTime.now());
        record.setLogEndLine(sink.currentLineNo());
        stepRepository.updateById(record);
        sink.endStep();
        broadcast(record);
    }

    /**
     * Marks the remaining steps skipped after a failure.
     * Sibling steps in a parallel group may have already finished and been persisted before the failing step,
     * so a blind insert would create duplicate rows for the same step number (two rows in the front-end step
     * list, broken progress denominator); step numbers already in the DB are skipped
     */
    private void skipRemaining(Long taskId, List<PipelineStepDef> steps, int fromIndex) {
        Set<Integer> recorded = stepRepository.findByTaskId(taskId).stream()
                .map(DeployTaskStep::getStepNo)
                .filter(Objects::nonNull)
                .collect(Collectors.toSet());
        for (int i = fromIndex; i < steps.size(); i++) {
            if (recorded.contains(i + 1)) {
                continue;
            }
            PipelineStepDef def = steps.get(i);
            DeployTaskStep record = new DeployTaskStep();
            record.setTaskId(taskId);
            record.setStepNo(i + 1);
            record.setName(def.getName());
            record.setType(def.getType());
            record.setStatus(TaskStatus.SKIPPED);
            stepRepository.insert(record);
            broadcast(record);
        }
    }

    /**
     * Pushes step status changes to subscribers (SSE event name: step)
     */
    private void broadcast(DeployTaskStep record) {
        try {
            logStreamService.sendStep(record.getTaskId(), toResp(record));
        } catch (Exception e) {
            log.debug("Failed to push SSE step event taskId={} stepNo={}", record.getTaskId(), record.getStepNo());
        }
    }

    /**
     * Converts the step entity to its response
     */
    public static TaskStepResp toResp(DeployTaskStep step) {
        return TaskStepResp.builder()
                .stepNo(step.getStepNo())
                .name(step.getName())
                .type(step.getType())
                .status(step.getStatus())
                .errorMsg(step.getErrorMsg())
                .startTime(step.getStartTime() == null ? null : step.getStartTime().format(FMT))
                .endTime(step.getEndTime() == null ? null : step.getEndTime().format(FMT))
                .logStartLine(step.getLogStartLine())
                .logEndLine(step.getLogEndLine())
                .build();
    }
}
