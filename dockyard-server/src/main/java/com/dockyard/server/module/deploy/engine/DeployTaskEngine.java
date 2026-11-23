package com.dockyard.server.module.deploy.engine;

import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.common.InstanceId;
import com.dockyard.server.module.deploy.event.TaskTerminalEvent;
import com.dockyard.server.module.deploy.flow.PipelineFlow;
import com.dockyard.server.module.deploy.flow.StepGateException;
import com.dockyard.server.module.deploy.repository.DeployLease;
import com.dockyard.server.module.deploy.repository.DeployLeaseRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskStepRepository;
import com.dockyard.server.module.deploy.step.StepContext;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.ssh.LocalCommandRunner;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.entity.DeployTaskStep;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.FutureTask;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.stream.Collectors;
import com.dockyard.server.common.Strings;
import com.dockyard.server.common.TaskStatus;

/**
 * Deploy task execution engine.
 * <ul>
 *   <li>Async execution on a thread pool with mutual exclusion: at most one task per server+service pair at any
 *       time. The mutex is backed by a database lease (t_deploy_lease), so it holds across instances too</li>
 *   <li>State machine: pending → running → success/failed/canceled/interrupted (manual cancel lands on canceled;
 *       leftovers from a dead instance are converged to interrupted by startup reconciliation/the watchdog)</li>
 *   <li>Watchdog (single scheduler thread, every watchdogIntervalSeconds): pending tasks older than 10 minutes are
 *       terminated; running tasks over the configured cap are interrupted on this instance only; lease heartbeat
 *       renewal, cross-instance cancel polling, and leftover convergence checks all hang on this cycle — no
 *       dedicated thread pool for them</li>
 * </ul>
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeployTaskEngine {

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** Max wait time in pending state (minutes) */
    private static final long PENDING_TIMEOUT_MINUTES = 10;

    private final DeployTaskRepository taskRepository;
    private final DeployTaskLogRepository taskLogRepository;
    private final DeployServiceRepository serviceRepository;
    private final DeployServerManager serverManager;
    private final SshExecutor sshExecutor;
    private final LogStreamService logStreamService;
    private final PipelineFlow pipelineFlow;
    private final DeployTaskStepRepository stepRepository;
    private final DeployLeaseRepository leaseRepository;
    private final JenkinsProperties properties;
    private final NotifyService notifyService;
    private final ApplicationEventPublisher eventPublisher;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** taskId → in-flight Future (used by cancel/watchdog; this instance only) */
    private final Map<Long, Future<?>> runningFutures = new ConcurrentHashMap<>();
    /** taskId → cancel-request flag (created on submit, removed when runTask ends; distinguishes manual cancel from failure terminal states, and doubles as this instance's task registry) */
    private final Map<Long, AtomicBoolean> cancelFlags = new ConcurrentHashMap<>();
    /** taskId → step-context reference held by the executing thread (aborts the command channel on cancel to unblock IO) */
    private final Map<Long, AtomicReference<StepContext>> runningContexts = new ConcurrentHashMap<>();

    private ThreadPoolTaskExecutor executor;
    private ScheduledExecutorService watchdog;

    @PostConstruct
    public void init() {
        executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(properties.getExecutorCoreSize());
        executor.setMaxPoolSize(properties.getExecutorMaxSize());
        executor.setQueueCapacity(200);
        executor.setThreadNamePrefix("deploy-task-");
        executor.setRejectedExecutionHandler(new ThreadPoolExecutor.AbortPolicy());
        executor.initialize();
        watchdog = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread thread = new Thread(r, "deploy-watchdog");
            thread.setDaemon(true);
            return thread;
        });
        long interval = properties.getWatchdogIntervalSeconds();
        watchdog.scheduleAtFixedRate(this::tick, interval, interval, TimeUnit.SECONDS);
        // Idle-period fallback flush: log lines only survive in the database, which is what history queries and
        // SSE replay read (see TaskLogSink)
        TaskLogSink.startIdleFlusher();
        log.info("Deploy task engine initialized (core threads {}, max threads {}, instance {})",
                properties.getExecutorCoreSize(), properties.getExecutorMaxSize(), InstanceId.CURRENT);
    }

    /**
     * Entry point of one watchdog cycle: lease maintenance first (sweep/heartbeat/cancel polling), then task
     * timeout convergence. Separate catch blocks keep a lease-side failure from swallowing task-side checks
     * and vice versa
     */
    private void tick() {
        try {
            maintainLeases();
        } catch (Exception e) {
            log.error("Lease heartbeat/cancel polling failed", e);
        }
        try {
            scanTimeoutTasks();
        } catch (Exception e) {
            log.error("Watchdog scan failed", e);
        }
    }

    /**
     * Startup reconciliation: converges pending/running tasks left over from a crashed predecessor instance (or
     * another instance) — lease expired or taken over by another task — to interrupted and releases their leases.
     * Bound to ApplicationReadyEvent instead of @PostConstruct: reconciliation depends on database connections and
     * thread pools being fully ready and must run after schema validation; in rolling restarts, active tasks on
     * surviving instances keep renewing their leases and are never touched
     */
    @EventListener(ApplicationReadyEvent.class)
    public void reconcileOnStartup() {
        try {
            LocalDateTime now = LocalDateTime.now();
            int interrupted = 0;
            for (DeployTask task : taskRepository.findUnfinished()) {
                if (cancelFlags.containsKey(task.getId())) {
                    // A task just submitted by this instance (normally there are none at ready-event time); leave it to us
                    continue;
                }
                DeployLease lease = leaseRepository.findByServiceKey(mutexKey(task));
                boolean leaseLive = lease != null && lease.getTaskId().equals(task.getId())
                        && lease.getLeaseExpireAt() != null && !lease.getLeaseExpireAt().isBefore(now);
                if (leaseLive) {
                    // The lease is still renewed by a live instance for the same task: not a leftover
                    continue;
                }
                interruptById(task, "Startup reconciliation: executing instance is gone or lease expired");
                interrupted++;
            }
            if (interrupted > 0) {
                log.warn("Startup reconciliation finished: {} leftover task(s) converged to interrupted (instance {})", interrupted, InstanceId.CURRENT);
            }
        } catch (Exception e) {
            log.error("Startup reconciliation failed (does not affect startup; the watchdog keeps converging)", e);
        }
    }

    /**
     * Lease maintenance (per watchdog cycle): sweeps leases referencing finished tasks, renews leases held by this
     * instance, executes cross-instance cancel requests, and reclaims leaked leases with no in-memory trace left
     */
    private void maintainLeases() {
        leaseRepository.expireDeadLeases();
        LocalDateTime now = LocalDateTime.now();
        for (DeployLease lease : leaseRepository.findByInstanceId(InstanceId.CURRENT)) {
            Long taskId = lease.getTaskId();
            boolean local = cancelFlags.containsKey(taskId);
            if (lease.getCancelRequested() != null && lease.getCancelRequested() == 1) {
                if (local) {
                    // Owner is on this instance: set the in-memory cancel flag and interrupt the executing thread;
                    // runTask finalizes the terminal state and releases the lease. The flag is not cleared right
                    // away — if the task has not finished by the next cycle, the cancel is applied again (idempotent)
                    cancelFlags.get(taskId).set(true);
                    interruptRunning(taskId);
                } else {
                    // Lease owned by this instance but the in-memory registry entry is gone (e.g. the thread was OOM-killed): converge directly so the slot is not held forever
                    DeployTask task = taskRepository.selectById(taskId);
                    if (task != null) {
                        cancelOrphan(task);
                    } else {
                        leaseRepository.release(lease.getServiceKey(), taskId);
                    }
                }
                continue;
            }
            if (local) {
                leaseRepository.renew(lease.getServiceKey(), taskId, properties.getLeaseSeconds());
            } else if (lease.getLeaseExpireAt() == null || lease.getLeaseExpireAt().isBefore(now)) {
                // In-memory registry entry is gone and the lease has expired: most likely a leftover from a failed
                // release on the terminal path
                leaseRepository.release(lease.getServiceKey(), taskId);
            }
        }
    }

    @PreDestroy
    public void destroy() {
        if (watchdog != null) {
            watchdog.shutdownNow();
        }
        if (executor != null) {
            executor.shutdown();
        }
        TaskLogSink.stopIdleFlusher();
    }

    /**
     * Submits the task for async execution (mutex: one task per server+service pair, adjudicated by the database
     * lease; an unexpired lease held by another instance also rejects the submission in multi-instance setups)
     *
     * @throws IllegalStateException the service is deploying, the same task is submitted twice, or the pool is saturated
     */
    public void submit(DeployTask task) {
        String key = mutexKey(task);
        // Double-submit guard for the same task: the lease is unique by service_key, so re-acquiring with the same
        // taskId always "wins against itself" and passes; the two executing threads would then trample each other's
        // same-named Map entries (later write overwrites, the first to finish clears), and the clearing side would
        // also delete the lease the owner still holds, breaking the mid-deploy mutex — hence block by task ID
        // before acquiring. Blocked before acquisition rather than after: lease ownership is untouched at that
        // point, so the rejection needs no synchronized rollback
        if (cancelFlags.putIfAbsent(task.getId(), new AtomicBoolean(false)) != null) {
            throw new IllegalStateException("Task #" + task.getId() + " of service ["
                    + task.getServiceName() + "] is already running; do not submit it again");
        }
        if (!leaseRepository.acquire(key, task.getId(), InstanceId.CURRENT, properties.getLeaseSeconds())) {
            cancelFlags.remove(task.getId());
            throw new IllegalStateException("Service [" + task.getServiceName() + "] already has a deploy task running; please try again later");
        }
        runningContexts.put(task.getId(), new AtomicReference<>());
        // Put the placeholder before submitting: there is a race between executor.submit returning and runTask's
        // finally removing the registration. If we put after submitting, a task that finishes instantly would have
        // its finally remove first and our put write later, leaving a permanent stale entry (cancel/heartbeat would
        // misjudge the task as still running). The placeholder enters the Map first and the real Future is swapped
        // in via replace(key, old, new): a failed swap means finally already cleaned up — do not revive the entry
        Future<?> placeholder = new FutureTask<Object>(() -> null);
        runningFutures.put(task.getId(), placeholder);
        try {
            Future<?> future = executor.submit(() -> runTask(task, key));
            runningFutures.replace(task.getId(), placeholder, future);
        } catch (Exception e) {
            runningFutures.remove(task.getId(), placeholder);
            cancelFlags.remove(task.getId());
            runningContexts.remove(task.getId());
            leaseRepository.release(key, task.getId());
            markStatus(task, TaskStatus.FAILED, "Task submission failed: " + e.getMessage());
            throw new IllegalStateException("Task submission failed: " + e.getMessage(), e);
        }
    }

    /**
     * Cancels a running/queued task. For tasks on this instance: set the cancel flag, interrupt the executing
     * thread and abort its command channels, with runTask finalizing the canceled state uniformly (thread
     * interruption does not reach a thread blocked on output-stream reads — only killing the process/dropping
     * the session truly stops it, same as the step-level timeout sentinel). For tasks on another instance:
     * mark cancel_requested on the lease instead, and the owner instance polls and executes it on its next
     * watchdog cycle (no middleware needed). A pending/running task with no lease is crash debris and is
     * converged to a terminal state in place
     *
     * @return true once cancellation has been initiated (executed here, the owner instance will be notified via
     *         polling, or the leftover was terminated in place)
     */
    public boolean cancel(Long taskId) {
        AtomicBoolean flag = cancelFlags.get(taskId);
        if (flag != null) {
            flag.set(true);
            // Within the placeholder-Future window a single interrupt may miss; also mark cancel_requested on the
            // lease so the next cycle catches it as a fallback
            leaseRepository.markCancelRequested(taskId);
            interruptRunning(taskId);
            return true;
        }
        DeployLease lease = leaseRepository.findByTaskId(taskId);
        LocalDateTime now = LocalDateTime.now();
        if (lease != null && lease.getLeaseExpireAt() != null && !lease.getLeaseExpireAt().isBefore(now)) {
            // Lease still alive: the owner instance (possibly this instance in a rare intermediate state) polls and lands the cancel
            leaseRepository.markCancelRequested(taskId);
            return true;
        }
        DeployTask task = taskRepository.selectById(taskId);
        if (task == null) {
            return false;
        }
        if (lease != null) {
            leaseRepository.release(lease.getServiceKey(), taskId);
        }
        return cancelOrphan(task);
    }

    /**
     * Interrupts a thread that has started executing and aborts its command channels; queued tasks keep their
     * Future untouched — runTask self-checks the cancel flag at startup and terminates on its own (interrupting
     * a queued task would prevent runTask from ever running, the mutex key would never be released, and the
     * service would report "running" forever)
     */
    private void interruptRunning(Long taskId) {
        Future<?> future = runningFutures.get(taskId);
        if (future == null) {
            return;
        }
        AtomicReference<StepContext> ref = runningContexts.get(taskId);
        StepContext ctx = ref == null ? null : ref.get();
        if (ctx == null) {
            return;
        }
        future.cancel(true);
        abortRunners(ctx);
    }

    /**
     * Aborts every command channel a step may use (kill child processes locally, drop SSH sessions), idempotent;
     * matches the abort logic of {@link PipelineFlow} step-level timeouts — aborting all is simplest and harmless
     */
    private void abortRunners(StepContext ctx) {
        for (CommandRunner runner : new CommandRunner[]{ctx.localRunner(), ctx.buildRunner(), ctx.remoteRunner()}) {
            if (runner == null) {
                continue;
            }
            try {
                runner.abort();
            } catch (Exception e) {
                log.debug("Failed to abort command channel: {}", e.getMessage());
            }
        }
    }

    /**
     * Main task execution flow
     */
    private void runTask(DeployTask task, String key) {
        Long taskId = task.getId();
        AtomicBoolean cancelFlag = cancelFlags.get(taskId);
        AtomicReference<StepContext> ctxRef = runningContexts.get(taskId);
        TaskLogSink sink = new TaskLogSink(taskId, taskLogRepository, logStreamService);
        String finalStatus = TaskStatus.FAILED;
        DeployService service = null;
        boolean needAutoRollback = false;
        // Finalization belongs to this thread by default: the submit registration (cancelFlags/runningContexts/
        // lease) was done by this very thread. The only exception is markRunning failing while the task is still
        // pending/running — that means another owner is running the same task; finalizing as usual would delete
        // the owner's lease and close the owner's log stream, breaking the mid-deploy mutex
        boolean ownsFinalization = true;
        try {
            // Canceled while queued: terminate directly and release the mutex key (future.cancel cannot be relied
            // on — this method would never run)
            if (cancelFlag != null && cancelFlag.get()) {
                sink.append("========== Task canceled ==========");
                markStatus(task, TaskStatus.CANCELED, "Task was manually canceled");
                finalStatus = TaskStatus.CANCELED;
                return;
            }
            if (!markRunning(task)) {
                // Already terminated by the watchdog (e.g. leftover pending after a service restart), or another
                // owner has it (concurrent submission of the same task)
                String currentStatus = currentStatus(taskId);
                log.warn("Task is no longer pending; this thread will not take over execution taskId={} status={}", taskId, currentStatus);
                // Terminal state already recorded: the finalizer may not hold this instance's SSE subscription, so
                // finalization still belongs to this thread;
                // not terminal: the owner is someone else — never touch the lease or the log stream
                ownsFinalization = isTerminalStatus(currentStatus);
                finalStatus = currentStatus == null ? TaskStatus.CANCELED : currentStatus;
                return;
            }
            sink.append("========== Task started " + LocalDateTime.now().format(LOG_TIME) + " ==========");
            sink.append("Server: " + task.getServerName() + " | Service: " + task.getServiceName()
                    + " | Action: " + task.getAction() + " | Tag: " + task.getDeployTag()
                    + (task.getProfile() == null || task.getProfile().isBlank() ? "" : " | profile: " + task.getProfile()));

            // Target server: the built-in platform-host record runs locally without SSH; remote servers go over
            // SSH (connection deferred to the first deploy-type step)
            DeployServer server;
            SshCommandRunner remoteSsh = null;
            CommandRunner remoteRunner;
            if (serverManager.isLocal(task.getServerId())) {
                server = serverManager.loadServer(task.getServerId());
                if (server.getStatus() == null || server.getStatus() != 1) {
                    throw new IllegalStateException("Target server is disabled");
                }
                sink.append("Target: " + server.getName() + " (platform host, deploy steps run directly on this machine)");
                remoteRunner = new LocalCommandRunner();
            } else {
                DeployServerManager.ServerWithCredential sw = serverManager.loadWithCredential(task.getServerId());
                if (sw == null) {
                    throw new IllegalStateException("Target server not found or deleted");
                }
                if (sw.server().getStatus() == null || sw.server().getStatus() != 1) {
                    throw new IllegalStateException("Target server is disabled");
                }
                server = sw.server();
                sink.append("Target server: " + server.getSshUser() + "@" + server.getHost() + ":" + server.getSshPort()
                        + " (SSH connection established when deploy steps run)");
                remoteSsh = new SshCommandRunner(sshExecutor, server, sw.plainCredential(),
                        () -> sink.append("Establishing SSH connection " + server.getSshUser() + "@" + server.getHost()
                                + ":" + server.getSshPort() + " ..."));
                remoteRunner = remoteSsh;
            }
            service = serviceRepository.selectById(task.getServiceId());
            if (service == null) {
                throw new IllegalStateException("Service not found or deleted");
            }

            SshCommandRunner buildSshRunner = null;
            try {
                // Build machine: build-type steps run over SSH when a remote build machine is configured; with
                // none configured or the built-in platform-host record, they run on the platform host
                CommandRunner buildRunner = new LocalCommandRunner();
                DeployServer buildServer = null;
                Long buildServerId = service.getBuildServerId();
                if (buildServerId == null) {
                    sink.append("Build location: platform host (no build machine configured for the service)");
                } else if (serverManager.isLocal(buildServerId)) {
                    // Built-in platform-host record: no SSH, executes directly on this machine (buildServer stays
                    // null, semantically the same as no build machine configured)
                    sink.append("Build location: platform host (built-in platform-host record)");
                } else if (buildServerId.equals(server.getId())) {
                    // Build and deploy on the same machine: reuse the target server session, no extra connection
                    // (when the target is local, the isLocal branch above already matched)
                    sink.append("Build location: the target server itself (build and deploy on the same machine)");
                    buildServer = server;
                    buildRunner = remoteRunner;
                } else {
                    DeployServerManager.ServerWithCredential buildSw = loadBuildServer(buildServerId, sink);
                    final DeployServer builder = buildSw.server();
                    buildServer = builder;
                    buildSshRunner = new SshCommandRunner(sshExecutor, builder, buildSw.plainCredential(),
                            () -> sink.append("Establishing build-machine SSH connection " + builder.getSshUser() + "@"
                                    + builder.getHost() + ":" + builder.getSshPort() + " ..."));
                    buildRunner = buildSshRunner;
                }

                List<PipelineStepDef> steps;
                Set<Integer> skipSuccessStepNos = null;
                Set<Integer> approvedGates = null;
                if (task.getRetryFromTaskId() != null) {
                    // Resume from breakpoint: reuse the original task's step snapshot, skipping its succeeded steps
                    DeployTask origin = taskRepository.selectById(task.getRetryFromTaskId());
                    if (origin == null || origin.getStepsSnapshot() == null || origin.getStepsSnapshot().isBlank()) {
                        throw new IllegalStateException("Original task not found or has no step snapshot; cannot resume");
                    }
                    steps = objectMapper.readValue(origin.getStepsSnapshot(),
                            new TypeReference<List<PipelineStepDef>>() { });
                    skipSuccessStepNos = stepRepository.findByTaskId(origin.getId()).stream()
                            .filter(s -> TaskStatus.SUCCESS.equals(s.getStatus()))
                            .map(DeployTaskStep::getStepNo)
                            .collect(Collectors.toSet());
                    // Gate resume: steps the original task already had approved will not pause again
                    approvedGates = origin.getRetryFromStepNo() == null
                            ? null : Set.of(origin.getRetryFromStepNo());
                    persistStepsSnapshot(task, steps);
                    sink.append("Resuming from task #" + origin.getId() + " step snapshot, skipping succeeded steps "
                            + new HashSet<>(skipSuccessStepNos));
                } else {
                    steps = resolveSteps(service);
                    applyBranchOverride(task, steps);
                    persistStepsSnapshot(task, steps);
                }
                stepRepository.deleteByTaskId(taskId);
                StepContext ctx = new StepContext(new LocalCommandRunner(), remoteRunner, server, service, task,
                        task.getDeployTag(), task.getProfile(), buildRunner, buildServer);
                // Register the context so cancel can abort command channels (registration counts as execution started)
                if (ctxRef != null) {
                    ctxRef.set(ctx);
                }
                pipelineFlow.run(ctx, steps, sink, skipSuccessStepNos, approvedGates);

                markStatus(task, TaskStatus.SUCCESS, null);
                finalStatus = TaskStatus.SUCCESS;
                sink.append("========== Task succeeded " + LocalDateTime.now().format(LOG_TIME) + " ==========");
                // After success, clean build workspaces per service config (failures keep the scene for troubleshooting/resume)
                cleanWorkspacesIfConfigured(service, buildRunner, buildServer != null, sink);
                // Success notification (sent when the service enables notifySuccess and has a webhook configured)
                notifyService.onTaskSuccessAsync(task);
            } finally {
                if (remoteSsh != null) {
                    remoteSsh.close();
                }
                if (buildSshRunner != null) {
                    buildSshRunner.close();
                }
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            boolean canceled = cancelFlag != null && cancelFlag.get();
            markStatus(task, canceled ? TaskStatus.CANCELED : TaskStatus.FAILED,
                    canceled ? "Task was manually canceled" : "Task thread was interrupted");
            sink.append("========== Task canceled ==========");
            if (canceled) {
                finalStatus = TaskStatus.CANCELED;
            }
        } catch (StepGateException gate) {
            // Manual-confirmation gate: task paused awaiting approval (not a failure — no notification, no auto
            // rollback); resumes from the breakpoint after approval
            markGatePaused(task, gate.getStepNo());
            sink.append("========== Task paused: step " + gate.getStepNo() + " awaiting manual confirmation ==========");
            finalStatus = TaskStatus.AWAITING_APPROVAL;
            log.info("Task paused at step {} awaiting manual confirmation taskId={}", gate.getStepNo(), taskId);
        } catch (Throwable e) {
            boolean canceled = cancelFlag != null && cancelFlag.get();
            if (canceled) {
                // Exceptions caused by the cancel (command errors after channels were aborted) are uniformly
                // treated as canceled, never misreported as failures
                markStatus(task, TaskStatus.CANCELED, "Task was manually canceled");
                sink.append("========== Task canceled ==========");
                finalStatus = TaskStatus.CANCELED;
            } else {
                String msg = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                markStatus(task, TaskStatus.FAILED, msg);
                sink.append("!!!!!!!! Task failed: " + msg);
                log.error("Deploy task execution failed taskId={}", taskId, e);
                // Failure notification sent async (swallows exceptions internally, never blocks the engine thread)
                notifyService.onTaskFailedAsync(task, msg);
                // When the service enables auto-rollback and a rollback target exists, submit a rollback task after this one ends
                needAutoRollback = shouldAutoRollback(task, service);
                if (needAutoRollback) {
                    sink.append("Auto-rollback on failure is enabled, rolling back to the previous successful version");
                } else if (service != null && service.getAutoRollback() != null && service.getAutoRollback() == 1) {
                    // If the switch is on but nothing happens, the reason must be recorded — otherwise ops only
                    // sees silence after failure. The most common case: the last successful tag equals this one
                    // (same tag rebuilt and redeployed), so there is no different version to fall back to
                    sink.append("Auto-rollback on failure is enabled, but not executed (this was not a tag change, "
                            + "this is itself a rollback task, or no successful deploy with a different tag exists "
                            + "to fall back to)");
                }
            }
        } finally {
            sink.close();
            // In-memory registration was written by this thread's submit; it must be cleared whether or not this
            // thread took over execution, or a permanent stale entry remains
            runningFutures.remove(taskId);
            cancelFlags.remove(taskId);
            runningContexts.remove(taskId);
            if (ownsFinalization) {
                leaseRepository.release(key, taskId);
                logStreamService.sendEnd(taskId, finalStatus);
            }
            if (needAutoRollback) {
                triggerAutoRollback(task);
            }
        }
    }

    /**
     * Loads and validates the service's build machine (existence + enabled status), then logs the build location
     */
    private DeployServerManager.ServerWithCredential loadBuildServer(Long buildServerId, TaskLogSink sink) {
        DeployServerManager.ServerWithCredential sw = serverManager.loadWithCredential(buildServerId);
        if (sw == null) {
            throw new IllegalStateException("Build machine not found or deleted");
        }
        DeployServer builder = sw.server();
        if (builder.getStatus() == null || builder.getStatus() != 1) {
            throw new IllegalStateException("Build machine is disabled: " + builder.getName());
        }
        sink.append("Build machine: " + builder.getSshUser() + "@" + builder.getHost() + ":" + builder.getSshPort()
                + " (build-type steps run there; SSH connection established at the first build step)");
        return sw;
    }

    /**
     * Whether to trigger auto-rollback on failure: the service switch is on, the task is not a rollback-type
     * task, and a "different from this one" historical success exists
     * <p>
     * Excludes the tag of the failed deployment itself: when an immutable tag fails, the most recent success is
     * that same tag (e.g. the same tag rebuilt and redeployed) — without filtering, we would "roll back" to the
     * very image that just broke the service: a wasted run recorded as success, polluting both history and DORA
     */
    private boolean shouldAutoRollback(DeployTask task, DeployService service) {
        if (service == null || service.getAutoRollback() == null || service.getAutoRollback() != 1) {
            return false;
        }
        // A failed rollback task itself never cascades into another rollback, avoiding loops
        if ("rollback".equals(task.getTriggerType()) || "auto_rollback".equals(task.getTriggerType())) {
            return false;
        }
        // Only version-change failures roll back: a failed stop/start/restart never swapped the container state,
        // and "rolling back" would just redeploy the old version — an extra pointless restart cycle
        if (!"update".equals(task.getAction())) {
            return false;
        }
        return hasRollbackTarget(task);
    }

    /** Whether a successful version different from this one exists to fall back to (the check and the executor must use the same query, otherwise we would decide to roll back yet find no target) */
    private boolean hasRollbackTarget(DeployTask task) {
        DeployTask lastSuccess = taskRepository.findLastSuccess(
                task.getServerId(), task.getServiceName(), task.getDeployTag());
        return lastSuccess != null && lastSuccess.getDeployTag() != null
                && !lastSuccess.getDeployTag().isBlank();
    }

    /**
     * Creates and submits the auto-rollback task (call after the current task releases the mutex key)
     */
    private void triggerAutoRollback(DeployTask failedTask) {
        DeployTask rollback = null;
        try {
            DeployTask lastSuccess = taskRepository.findLastSuccess(
                    failedTask.getServerId(), failedTask.getServiceName(), failedTask.getDeployTag());
            if (lastSuccess == null || lastSuccess.getDeployTag() == null || lastSuccess.getDeployTag().isBlank()) {
                return;
            }
            rollback = new DeployTask();
            rollback.setServerId(failedTask.getServerId());
            rollback.setServerName(failedTask.getServerName());
            rollback.setServiceId(failedTask.getServiceId());
            rollback.setServiceName(failedTask.getServiceName());
            // Environment ownership must carry over: a rollback task missing envId becomes invisible in the
            // environment view/environment stats/DORA metrics — exactly the recovery record missing when an
            // incident strikes
            rollback.setEnvId(failedTask.getEnvId());
            rollback.setAction("update");
            rollback.setDeployTag(lastSuccess.getDeployTag());
            // Same semantics as a manual rollback: restore the startup params of that successful deploy (profile
            // decides whether SPRING_PROFILES_ACTIVE is exported); swapping only the tag risks booting on the
            // wrong environment
            rollback.setProfile(lastSuccess.getProfile());
            rollback.setJvmOpts(lastSuccess.getJvmOpts());
            rollback.setTriggerType("auto_rollback");
            rollback.setTriggerBy("system");
            rollback.setStatus(TaskStatus.PENDING);
            taskRepository.insert(rollback);
            submit(rollback);
            log.warn("Task failure auto-rolled back failedTaskId={} rollbackTaskId={} service={} tag={}",
                    failedTask.getId(), rollback.getId(), failedTask.getServiceName(), lastSuccess.getDeployTag());
        } catch (Exception e) {
            log.error("Failed to create auto-rollback task failedTaskId={}", failedTask.getId(), e);
            if (rollback != null && rollback.getId() != null) {
                markStatus(rollback, TaskStatus.FAILED, "Auto-rollback task submission failed: " + e.getMessage());
            }
        }
    }

    /**
     * Resolves the service pipeline steps: uses the configured pipelineSteps when present, otherwise synthesizes
     * equivalent default steps from the legacy deployType (zero-migration compatibility for existing services)
     */
    List<PipelineStepDef> resolveSteps(DeployService service) {
        String pipelineSteps = service.getPipelineSteps();
        if (pipelineSteps != null && !pipelineSteps.isBlank()) {
            try {
                List<PipelineStepDef> steps = objectMapper.readValue(pipelineSteps,
                        new TypeReference<List<PipelineStepDef>>() { });
                if (!steps.isEmpty()) {
                    return steps;
                }
            } catch (Exception e) {
                throw new IllegalStateException("Failed to parse the service pipeline step config; re-save the service", e);
            }
        }
        return synthDefaultSteps(service);
    }

    /**
     * Branch override: when a branch/tag was specified at task creation, replace the git_checkout step's branch
     * (repo-management-driven deploys; applied before the snapshot is persisted, visible to resume/audit)
     */
    private void applyBranchOverride(DeployTask task, List<PipelineStepDef> steps) {
        String branch = task.getBranchOverride();
        if (branch == null || branch.isBlank()) {
            return;
        }
        for (PipelineStepDef def : steps) {
            if ("git_checkout".equals(def.getType()) && def.getConfig() != null) {
                def.getConfig().put("branch", branch);
            }
        }
    }

    /**
     * Synthesizes default steps from the legacy deployType
     * <ul>
     *   <li>docker_compose → compose_deploy (deployDir from service config)</li>
     *   <li>custom_script → script (commands from the service's scriptCommands)</li>
     *   <li>appends a health_check step when the service has healthCheckUrl configured</li>
     * </ul>
     */
    List<PipelineStepDef> synthDefaultSteps(DeployService service) {
        List<PipelineStepDef> steps = new ArrayList<>();
        if ("custom_script".equals(service.getDeployType())) {
            List<String> commands = parseScriptCommands(service.getScriptCommands());
            Map<String, Object> config = new java.util.HashMap<>();
            config.put("commands", commands);
            steps.add(buildStep("script", "Run script", config));
        } else {
            Map<String, Object> config = new java.util.HashMap<>();
            config.put("deployDir", service.getDeployDir());
            steps.add(buildStep("compose_deploy", "Compose deploy", config));
        }
        String healthUrl = service.getHealthCheckUrl();
        if (healthUrl != null && !healthUrl.isBlank()) {
            Map<String, Object> config = new java.util.HashMap<>();
            config.put("url", healthUrl);
            config.put("timeoutSeconds", service.getHealthTimeoutSeconds());
            config.put("intervalSeconds", service.getHealthIntervalSeconds());
            steps.add(buildStep("health_check", "Health check", config));
        }
        return steps;
    }

    private PipelineStepDef buildStep(String type, String name, Map<String, Object> config) {
        PipelineStepDef step = new PipelineStepDef();
        step.setType(type);
        step.setName(name);
        step.setConfig(config);
        return step;
    }

    List<String> parseScriptCommands(String scriptCommands) {
        if (scriptCommands == null || scriptCommands.isBlank()) {
            throw new IllegalStateException("custom_script service has no command sequence configured");
        }
        try {
            List<String> commands = objectMapper.readValue(scriptCommands,
                    new TypeReference<List<String>>() { });
            if (commands.isEmpty()) {
                throw new IllegalStateException("Command sequence cannot be empty");
            }
            return commands;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse the command sequence (must be a JSON array)", e);
        }
    }

    /**
     * Persists the step snapshot onto the task (guards running tasks from mid-flight config changes)
     */
    private void persistStepsSnapshot(DeployTask task, List<PipelineStepDef> steps) {
        try {
            String snapshot = objectMapper.writeValueAsString(steps);
            task.setStepsSnapshot(snapshot);
            LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
            wrapper.eq(DeployTask::getId, task.getId())
                    .set(DeployTask::getStepsSnapshot, snapshot);
            taskRepository.update(null, wrapper);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to persist the step snapshot", e);
        }
    }

    /**
     * Watchdog: timeout-interrupts tasks on this instance + converges leftovers from other instances.
     * The criterion changed from "blindly kill by duration" to "is the lease alive": tasks executing normally on
     * another instance keep renewing their lease and are never touched; slow builds on this instance are only
     * interrupted past the configured cap (overridable per service) — normal slow builds are no longer killed
     * unconditionally
     */
    private void scanTimeoutTasks() {
        LocalDateTime now = LocalDateTime.now();
        for (DeployTask task : taskRepository.findUnfinished()) {
            boolean local = cancelFlags.containsKey(task.getId());
            if (TaskStatus.PENDING.equals(task.getStatus())) {
                if (task.getCreatedAt() == null
                        || !task.getCreatedAt().isBefore(now.minusMinutes(PENDING_TIMEOUT_MINUTES))) {
                    continue;
                }
                if (local) {
                    failById(task, "Task not executed for too long (over " + PENDING_TIMEOUT_MINUTES
                            + " minutes); terminated automatically");
                    continue;
                }
                if (isLeaseHeldBy(leaseRepository.findByServiceKey(mutexKey(task)), task.getId(), now)) {
                    // Queued on another instance — that instance's own watchdog is responsible; never steal
                    // the termination right across instances
                    continue;
                }
                interruptById(task, "Task not executed for too long with no live lease (over "
                        + PENDING_TIMEOUT_MINUTES + " minutes); converged as an instance leftover");
            } else if (TaskStatus.RUNNING.equals(task.getStatus())) {
                if (local) {
                    long maxSeconds = resolveMaxRunningSeconds(task);
                    if (task.getStartTime() != null
                            && task.getStartTime().isBefore(now.minusSeconds(maxSeconds))) {
                        // Interrupt the executing thread and abort its command channels; runTask records the
                        // status uniformly
                        interruptRunning(task.getId());
                        log.warn("Task interrupted for exceeding the running cap taskId={} (cap {} seconds)", task.getId(), maxSeconds);
                    }
                    continue;
                }
                DeployLease lease = leaseRepository.findByServiceKey(mutexKey(task));
                if (isLeaseHeldBy(lease, task.getId(), now)) {
                    // Executing normally on another instance (lease keeps renewing); skip
                    continue;
                }
                // Lease expired/taken over by another task/absent: the owner most likely crashed.
                // staleTaskThresholdSeconds grants extra grace for heartbeat delay and clock skew between hosts
                LocalDateTime staleSince = lease != null && lease.getLeaseExpireAt() != null
                        ? lease.getLeaseExpireAt() : task.getStartTime();
                if (staleSince == null
                        || !staleSince.isBefore(now.minusSeconds(properties.getStaleTaskThresholdSeconds()))) {
                    continue;
                }
                interruptById(task, "Task is running but its lease is dead (owner instance lost or crashed); converged");
            }
        }
    }

    /**
     * Whether the lease is indeed held live by this task: a lease exists on the key, belongs to the task, and is
     * not expired — any of the three missing means nobody occupies it
     */
    private boolean isLeaseHeldBy(DeployLease lease, Long taskId, LocalDateTime now) {
        return lease != null && taskId.equals(lease.getTaskId())
                && lease.getLeaseExpireAt() != null && !lease.getLeaseExpireAt().isBefore(now);
    }

    /**
     * Max allowed execution time: service-level override first, global default when unset
     */
    private long resolveMaxRunningSeconds(DeployTask task) {
        Integer override = task.getServiceName() == null ? null
                : properties.getExecutorMaxRunningSecondsByService().get(task.getServiceName());
        return override != null && override > 0 ? override : properties.getExecutorMaxRunningSeconds();
    }

    /**
     * Converges leftover pending/running tasks executed by other instances to interrupted (distinct from the
     * business-failure FAILED): a CAS update guards against racing the owner instance's normal finalization;
     * steps are finalized, the lease released and the terminal event published only when the CAS succeeds
     */
    private void interruptById(DeployTask task, String errorMsg) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, task.getId())
                .in(DeployTask::getStatus, TaskStatus.PENDING, TaskStatus.RUNNING)
                .set(DeployTask::getStatus, TaskStatus.INTERRUPTED)
                .set(DeployTask::getEndTime, LocalDateTime.now())
                .set(DeployTask::getCostMs, task.getStartTime() == null ? null
                        : task.getStartTime().until(LocalDateTime.now(), ChronoUnit.MILLIS))
                .set(DeployTask::getErrorMsg, Strings.truncate(errorMsg, Strings.ERROR_MSG_MAX));
        if (taskRepository.update(null, wrapper) == 0) {
            // The owner instance happened to finalize normally; nothing to converge
            return;
        }
        finishStaleSteps(task.getId(), TaskStatus.INTERRUPTED, errorMsg);
        leaseRepository.release(mutexKey(task), task.getId());
        task.setStatus(TaskStatus.INTERRUPTED);
        log.warn("Leftover task converged to interrupted taskId={} reason={}", task.getId(), errorMsg);
        publishTerminal(task.getId(), TaskStatus.INTERRUPTED);
        closeStreams(task.getId(), TaskStatus.INTERRUPTED);
    }

    /**
     * Terminates lease-less pending/running leftovers directly as canceled (user-initiated cancel hitting a
     * crashed/gone owner); same shape as interruptById but the terminal state respects user intent; returns
     * whether it actually terminated the task
     */
    private boolean cancelOrphan(DeployTask task) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, task.getId())
                .in(DeployTask::getStatus, TaskStatus.PENDING, TaskStatus.RUNNING)
                .set(DeployTask::getStatus, TaskStatus.CANCELED)
                .set(DeployTask::getEndTime, LocalDateTime.now())
                .set(DeployTask::getCostMs, task.getStartTime() == null ? null
                        : task.getStartTime().until(LocalDateTime.now(), ChronoUnit.MILLIS))
                .set(DeployTask::getErrorMsg, Strings.truncate("Task was manually canceled (the executing instance is gone)", Strings.ERROR_MSG_MAX));
        if (taskRepository.update(null, wrapper) == 0) {
            return false;
        }
        finishStaleSteps(task.getId(), TaskStatus.CANCELED, "Task was manually canceled (the executing instance is gone)");
        leaseRepository.release(mutexKey(task), task.getId());
        task.setStatus(TaskStatus.CANCELED);
        log.warn("Leftover task terminated as canceled taskId={}", task.getId());
        publishTerminal(task.getId(), TaskStatus.CANCELED);
        closeStreams(task.getId(), TaskStatus.CANCELED);
        return true;
    }

    /**
     * Cleans build workspaces when the service enables cleanWorkspace
     * <p>
     * Platform host cleans with local-shell semantics (Windows compatible); remote build machines use {@code rm -rf}.
     * Paths come from the steps' workspace config fields and must be absolute and not the root directory, to
     * prevent accidental deletion
     */
    private void cleanWorkspacesIfConfigured(DeployService service, CommandRunner buildRunner,
                                             boolean remoteBuild, TaskLogSink sink) {
        if (service.getCleanWorkspace() == null || service.getCleanWorkspace() != 1) {
            return;
        }
        DeployService current = serviceRepository.selectById(service.getId());
        if (current == null || current.getCleanWorkspace() == null || current.getCleanWorkspace() != 1) {
            return;
        }
        Set<String> paths = collectWorkspacePaths(current);
        if (paths.isEmpty()) {
            sink.append(">>> Workspace cleanup: no workspace configured in the pipeline, skipping");
            return;
        }
        sink.append("");
        sink.append(">>> Workspace cleanup (" + (remoteBuild ? "build machine" : "platform host")
                + ", clean-after-success enabled) ");
        for (String path : paths) {
            if (!isCleanableWorkspace(path, remoteBuild)) {
                sink.append(">>> Workspace cleanup: invalid path, skipping " + path);
                continue;
            }
            try {
                String command = remoteBuild ? "rm -rf '" + path + "'" : LocalShell.deleteRecursivelyCommand(path);
                int exit = buildRunner.run(command, sink::append);
                sink.append(exit == 0 ? ">>> Workspace cleaned: " + path
                        : ">>> Workspace cleanup failed (exit code " + exit + "): " + path);
            } catch (Exception e) {
                sink.append(">>> Workspace cleanup error: " + path + " - " + e.getMessage());
            }
        }
    }

    /**
     * Whether the workspace path is safe to delete: local paths per host-absolute rules, build-machine paths per
     * POSIX-absolute rules
     */
    private boolean isCleanableWorkspace(String path, boolean remoteBuild) {
        if (path.contains("..") || "/".equals(path)) {
            return false;
        }
        // A remote build machine may be Windows (drive-letter paths); local paths are judged by platform-host shape
        return remoteBuild
                ? (path.startsWith("/") || LocalShell.isWindowsStylePath(path))
                : LocalShell.isAbsoluteLocalPath(path);
    }

    /**
     * Absolute-path check: host-local absolute path or POSIX absolute path (remote build machines)
     */
    private boolean isAbsolutePath(String path) {
        return path.startsWith("/") || LocalShell.isAbsoluteLocalPath(path);
    }

    /**
     * Collects every workspace path in the service pipeline (workspace config of git_checkout/docker_run)
     * <p>
     * Accepts both host-absolute and POSIX-absolute paths: when the build machine is Linux, paths look like
     * {@code /data/build/x} and must be recognized even though the platform runs on Windows; final validity is
     * re-checked by {@link #isCleanableWorkspace} per execution location
     */
    Set<String> collectWorkspacePaths(DeployService service) {
        Set<String> paths = new LinkedHashSet<>();
        try {
            for (PipelineStepDef step : resolveSteps(service)) {
                if (step.getConfig() == null) {
                    continue;
                }
                Object workspace = step.getConfig().get("workspace");
                if (workspace instanceof String path && !path.isBlank()
                        && isAbsolutePath(path.trim())) {
                    paths.add(path.trim());
                }
            }
        } catch (Exception e) {
            log.warn("Failed to collect workspace paths service={}", service.getName(), e);
        }
        return paths;
    }

    private String mutexKey(DeployTask task) {
        return DeployLeaseRepository.serviceKey(task.getServerId(), task.getServiceName());
    }

    /**
     * Gate pause: sets the task to awaiting_approval and records the step number to confirm (resume from this
     * breakpoint once approved)
     */
    private void markGatePaused(DeployTask task, int stepNo) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, task.getId())
                .set(DeployTask::getStatus, TaskStatus.AWAITING_APPROVAL)
                .set(DeployTask::getRetryFromStepNo, stepNo)
                .set(DeployTask::getErrorMsg, "Step " + stepNo + " awaiting manual confirmation");
        taskRepository.update(null, wrapper);
        task.setStatus(TaskStatus.AWAITING_APPROVAL);
        task.setRetryFromStepNo(stepNo);
        task.setErrorMsg("Step " + stepNo + " awaiting manual confirmation");
    }

    /**
     * Current persisted task status (null when the task row is gone)
     */
    private String currentStatus(Long taskId) {
        DeployTask current = taskRepository.selectById(taskId);
        return current == null ? null : current.getStatus();
    }

    /**
     * Whether the task is terminal (no executing thread will advance it anymore); a missing task row counts as
     * terminal too. awaiting_approval is not terminal: a gate-paused task may re-enter the queue only after its
     * owner thread finalizes
     */
    private boolean isTerminalStatus(String status) {
        return status == null || TaskStatus.SUCCESS.equals(status) || TaskStatus.FAILED.equals(status)
                || TaskStatus.CANCELED.equals(status) || TaskStatus.INTERRUPTED.equals(status);
    }

    /**
     * Atomically moves pending to running; returns false on failure (already terminal / not pending)
     */
    private boolean markRunning(DeployTask task) {
        LocalDateTime now = LocalDateTime.now();
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, task.getId())
                .eq(DeployTask::getStatus, TaskStatus.PENDING)
                .set(DeployTask::getStatus, TaskStatus.RUNNING)
                .set(DeployTask::getStartTime, now);
        boolean ok = taskRepository.update(null, wrapper) > 0;
        if (ok) {
            task.setStatus(TaskStatus.RUNNING);
            task.setStartTime(now);
        }
        return ok;
    }

    /**
     * Records the task terminal state (endTime/costMs/errorMsg)
     */
    private void markStatus(DeployTask task, String status, String errorMsg) {
        LocalDateTime now = LocalDateTime.now();
        Long costMs = task.getStartTime() == null ? null
                : task.getStartTime().until(now, ChronoUnit.MILLIS);
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, task.getId())
                .set(DeployTask::getStatus, status)
                .set(DeployTask::getEndTime, now)
                .set(DeployTask::getCostMs, costMs)
                .set(errorMsg != null, DeployTask::getErrorMsg, Strings.truncate(errorMsg, Strings.ERROR_MSG_MAX));
        taskRepository.update(null, wrapper);
        task.setStatus(status);
        task.setEndTime(now);
        task.setCostMs(costMs);
        task.setErrorMsg(errorMsg);
        finishStaleSteps(task.getId(), status, errorMsg);
        publishTerminal(task.getId(), status);
    }

    /**
     * Backstop: when a task lands on a terminal state, synchronously finalizes steps still pending/running,
     * covering paths that never go through PipelineFlow's normal finalization (watchdog termination, thread
     * interruption, cancel landing between steps, etc.) so we never end up with a terminal task whose steps are
     * stuck at "running" forever; unfinished steps of a succeeded task (should not happen) become skipped
     */
    private void finishStaleSteps(Long taskId, String taskStatus, String errorMsg) {
        String stepStatus = TaskStatus.SUCCESS.equals(taskStatus) ? TaskStatus.SKIPPED : taskStatus;
        LambdaUpdateWrapper<DeployTaskStep> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTaskStep::getTaskId, taskId)
                .in(DeployTaskStep::getStatus, TaskStatus.PENDING, TaskStatus.RUNNING)
                .set(DeployTaskStep::getStatus, stepStatus)
                .set(errorMsg != null, DeployTaskStep::getErrorMsg, Strings.truncate(errorMsg, Strings.ERROR_MSG_MAX))
                .set(DeployTaskStep::getEndTime, LocalDateTime.now());
        int updated = stepRepository.update(null, wrapper);
        if (updated > 0) {
            log.warn("Finalized non-terminal steps taskId={} count={} stepStatus={}", taskId, updated, stepStatus);
        }
    }

    /**
     * Publishes the task terminal event (success/failed/canceled/interrupted): subscribers (e.g. pipeline-group
     * advancement) react event-driven instead of high-frequency polling; publish failures never affect the engine
     */
    private void publishTerminal(Long taskId, String status) {
        if (!isTerminalStatus(status)) {
            return;
        }
        try {
            eventPublisher.publishEvent(new TaskTerminalEvent(taskId, status));
        } catch (Exception e) {
            log.warn("Failed to publish task terminal event taskId={} status={}", taskId, status, e);
        }
    }

    /**
     * Marks an unfinished task failed directly (without an executing thread; watchdog/leftover cleanup use)
     */
    private void failById(DeployTask task, String errorMsg) {
        LambdaUpdateWrapper<DeployTask> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployTask::getId, task.getId())
                .in(DeployTask::getStatus, TaskStatus.PENDING, TaskStatus.RUNNING)
                .set(DeployTask::getStatus, TaskStatus.FAILED)
                .set(DeployTask::getEndTime, LocalDateTime.now())
                .set(DeployTask::getErrorMsg, Strings.truncate(errorMsg, Strings.ERROR_MSG_MAX));
        taskRepository.update(null, wrapper);
        finishStaleSteps(task.getId(), TaskStatus.FAILED, errorMsg);
        log.warn("Timed-out task terminated taskId={} reason={}", task.getId(), errorMsg);
        publishTerminal(task.getId(), TaskStatus.FAILED);
        closeStreams(task.getId(), TaskStatus.FAILED);
    }

    /**
     * Terminal states settled by the watchdog/orphan-cleanup threads must also close the task's SSE subscriptions
     * right after the DB write. The normal execution path finalizes in runTask's finally, but when the owner
     * instance crashes/vanishes no such finally runs — the hanging frontend connection receives neither end nor
     * complete, and the log drawer would stay on "live tracking" forever
     */
    private void closeStreams(Long taskId, String status) {
        try {
            logStreamService.sendEnd(taskId, status);
        } catch (Exception e) {
            log.debug("Failed to close log streams after convergence taskId={}", taskId, e);
        }
    }
}
