package com.dockyard.server.module.deploy.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.DeployTaskEngine;
import com.dockyard.server.module.deploy.flow.PipelineFlow;
import com.dockyard.server.module.deploy.repository.DeployLeaseRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskStepRepository;
import com.dockyard.server.module.env.repository.DeployEnvRepository;
import com.dockyard.server.module.env.repository.DeployServiceEnvRepository;
import com.dockyard.server.module.env.service.EnvService;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.LocalCommandRunner;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.entity.DeployEnv;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployServiceEnv;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.entity.DeployTaskStep;
import com.dockyard.server.domain.entity.DeployTaskLog;
import com.dockyard.server.domain.dto.req.DeployTaskCreateReq;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import com.dockyard.server.domain.dto.req.PromoteReq;
import com.dockyard.server.domain.dto.req.RejectReq;
import com.dockyard.server.domain.dto.req.RollbackReq;
import com.dockyard.server.domain.dto.req.VersionDiffReq;
import com.dockyard.server.domain.dto.req.TaskBatchReq;
import com.dockyard.server.domain.dto.req.TaskListReq;
import com.dockyard.server.domain.dto.req.TaskLogReq;
import com.dockyard.server.domain.dto.resp.TaskLogResp;
import com.dockyard.server.domain.dto.resp.BatchResultResp;
import com.dockyard.server.domain.dto.resp.TaskResp;
import com.dockyard.server.domain.dto.resp.TaskStepResp;
import com.dockyard.server.domain.dto.resp.VersionDiffResp;
import com.dockyard.server.domain.dto.resp.VersionTimelineResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import com.dockyard.server.common.Strings;
import com.dockyard.server.common.TaskStatus;

/**
 * Deploy task management: create/rollback/query/cancel/logs/server container status
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeployTaskManager {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Preflight disk threshold: 1GB (in KB) */
    private static final long DISK_MIN_FREE_KB = 1024L * 1024L;

    /**
     * Directory fields that build-type steps write on the build machine; preflight probes workspace
     * writability from them: git_checkout mkdir -p's the workspace, docker_run mounts it into the
     * container / uses it as working dir, docker_build cd's straight into the context dir. When the run
     * user cannot create them, the problem only surfaces when the step actually executes
     */
    private static final Map<String, String> BUILD_DIR_FIELDS = Map.of(
            "git_checkout", "workspace",
            "docker_run", "workspace",
            "docker_build", "contextDir");

    /** Preflight probe-session host identifier: platform host (no build machine configured, or pointing at the built-in local record) */
    private static final String PLATFORM_HOST = "platform";

    /** Preflight probe-session host identifier prefix: dedicated build machine */
    private static final String SERVER_HOST_PREFIX = "server:";

    /** For preflight display: execution location when no build machine is configured */
    private static final String PLATFORM_LOCATION = "platform host";

    /** Key in the preflight session output identifying the executor's shell flavor (uname -s: Linux/Darwin/MINGW64_NT-...) */
    private static final String OS_KEY = "os";

    /** Shell-flavor probe clause: uname -s does not exist on Windows (cmd/PowerShell), degrades to unknown */
    private static final String OS_PROBE_CLAUSE = "echo os=$(uname -s 2>/dev/null || echo unknown)";

    /**
     * Docker probe clause, split into three keys so that "not installed" and "the daemon is unreachable" stop
     * collapsing into one line (the old single {@code docker version --format ... 2>/dev/null || echo missing}
     * threw away the only useful clue, so a socket-permission problem read as "Docker is not installed"):
     * <ul>
     *   <li>{@code docker_cli} - presence of the CLI ({@code docker --version} never contacts the daemon)</li>
     *   <li>{@code docker} - engine version; the key stays absent when the daemon is unreachable</li>
     *   <li>{@code docker_err} - first stderr line of {@code docker info}, the clue separating socket permission
     *       from a stopped daemon. It is also emitted when the daemon is healthy but printing warnings
     *       (e.g. bridge-nf-call-iptables), hence it is only read when {@code docker} is missing</li>
     * </ul>
     * Values are prefixed with sed instead of {@code echo $v}: sed leaves the message verbatim, while an
     * unquoted substitution would undergo word splitting and globbing. Package-private so tests can pin the
     * no-double-quote invariant required by {@link #buildPreflightCommand}
     */
    static final String DOCKER_PROBE_CLAUSE = String.join("; ",
            "echo docker_cli=$(docker --version >/dev/null 2>&1 && echo ok || echo missing)",
            "docker version --format '{{.Server.Version}}' 2>/dev/null | sed 's/^/docker=/'",
            "docker info 2>&1 >/dev/null | head -n 1 | sed 's/^/docker_err=/'; true");

    /**
     * Compose probe clause: version on stdout, the failure reason on stderr (the plugin being absent and the
     * CLI being absent look identical otherwise)
     */
    static final String COMPOSE_PROBE_CLAUSE = String.join("; ",
            "docker compose version --short 2>/dev/null | sed 's/^/compose=/'",
            "docker compose version 2>&1 >/dev/null | head -n 1 | sed 's/^/compose_err=/'; true");

    /** SSE replay per-request line cap: long task logs can reach tens of thousands of lines; replaying all at once stuffs the whole log into one response */
    private static final int SSE_REPLAY_LIMIT = 2000;

    /** Log query API per-request line cap */
    private static final int LOG_QUERY_LIMIT = 20000;

    /**
     * Build-machine directory probe item
     *
     * @param service   owning service (preflight item scope)
     * @param dir       directory to probe (not always probeable; when not, preflight gives a path-shape verdict)
     * @param hostKey   probe-session host ({@link #PLATFORM_HOST} or {@code server:<id>})
     * @param key       key of the probe result in the session output ({@code ws:<service-name>:<index>})
     * @param stepTypes build-type step types referencing the directory, to tell workspace from build context
     */
    private record WorkspaceProbe(String service, String dir, String hostKey, String key,
                                  Set<String> stepTypes) {

        /** Referenced only as docker_build's context dir: displayed separately as "build context" instead of blending into a duplicate workspace line */
        boolean contextOnly() {
            return stepTypes.size() == 1 && stepTypes.contains("docker_build");
        }

        /** Key of the second probe item for the same directory (stale artifact scan) */
        String artifactKey() {
            return key.replaceFirst("^ws:", "art:");
        }
    }

    /**
     * Executor-side info for one preflight run: execution location, probe-session failure reasons, shell flavor (uname -s)
     * <p>
     * This class is a singleton; these maps must be created per preflight call, never as fields (state would leak across requests)
     */
    private record ProbeContext(String mainHost, boolean execOk,
                                Map<String, String> locations,
                                Map<String, String> errors,
                                Map<String, String> osByHost) {
    }

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final DeployTaskRepository taskRepository;
    private final DeployTaskLogRepository taskLogRepository;
    private final DeployTaskStepRepository taskStepRepository;
    private final DeployLeaseRepository leaseRepository;
    private final DeployServiceRepository serviceRepository;
    private final DeployServerManager serverManager;
    private final SshExecutor sshExecutor;
    private final DeployTaskEngine taskEngine;
    private final LogStreamService logStreamService;
    private final AuditService auditService;
    private final EnvService envService;
    private final DeployEnvRepository envRepository;
    private final DeployServiceEnvRepository serviceEnvRepository;
    private final TransactionTemplate transactionTemplate;

    /**
     * Creates deploy tasks (multi-service batch, one task per service)
     * <p>
     * Three phases: validate all services and build the task entities first → batch insert in one
     * transaction → enqueue one by one after commit. The original implementation validated/inserted/enqueued
     * as it went: when the 3rd service failed validation the first two were already deploying. Batch
     * submission means "this batch takes effect together" — a mid-way failure must leave nothing behind
     * (including no inserted-but-never-executed pending rows)
     */
    public List<TaskResp> createTasks(DeployTaskCreateReq req) {
        DeployServerManager.ServerWithCredential sw = requireTargetServer(req.getServerId());
        String action = req.getAction() == null ? "update" : req.getAction();
        CommandValidator.validateJvmOpts(req.getJvmOpts());
        // Environment constraints: reject new releases outside freeze periods / release windows (update actions only; stop/start/restart are exempt)
        if ("update".equals(action)) {
            String denied = envService.checkUpdateAllowed(req.getServerId());
            if (denied != null) {
                throw new IllegalStateException(denied);
            }
        }
        Long envId = envService.envIdOfServer(req.getServerId());
        boolean envApproval = envService.envRequireApproval(req.getServerId());
        String operator = operator();

        List<DeployTask> prepared = new ArrayList<>();
        for (Long serviceId : req.getServiceIds()) {
            DeployService service = serviceRepository.selectById(serviceId);
            if (service == null) {
                throw new IllegalArgumentException("Service not found: " + serviceId);
            }
            if (service.getStatus() == null || service.getStatus() != 1) {
                throw new IllegalArgumentException("Service is disabled: " + service.getName());
            }
            // The pre-check queries the lease rather than the task table: tasks submitted on other instances are
            // not visible locally in time in multi-instance setups, while the lease is the authoritative global
            // mutex record, and status rows of just-finished tasks may briefly linger
            if (leaseRepository.isOccupied(req.getServerId(), service.getName())) {
                // Boilerplate migration point 1/3: concurrent-deploy conflict is the typical frontend
                // branch-on-error-code scenario, hence JenkinsBizException
                throw new JenkinsBizException(JenkinsErrorCode.DEPLOY_CONFLICT,
                        "Service [" + service.getName() + "] already has a deploy task running");
            }
            String tag = (req.getDeployTag() == null || req.getDeployTag().isBlank())
                    ? service.getDefaultTag() : req.getDeployTag();
            if ("update".equals(action)) {
                CommandValidator.checkedToken(tag, "image tag");
            }
            // Branch override only applies when the service pipeline contains a git_checkout step (repo-management-driven deploys)
            String branchOverride = null;
            if (req.getBranch() != null && !req.getBranch().isBlank()) {
                CommandValidator.checkedToken(req.getBranch(), "branch");
                if (!hasGitCheckoutStep(service)) {
                    throw new IllegalArgumentException("Service [" + service.getName()
                            + "] has no git_checkout step configured; a branch cannot be specified");
                }
                branchOverride = req.getBranch();
            }
            // With service- or environment-level approval enabled the task first enters awaiting-approval and is enqueued after a permitted user confirms
            boolean needApproval = envApproval
                    || (service.getApprovalRequired() != null && service.getApprovalRequired() == 1);

            DeployTask task = new DeployTask();
            task.setServerId(req.getServerId());
            task.setServerName(sw.server().getName());
            task.setServiceId(serviceId);
            task.setServiceName(service.getName());
            task.setEnvId(envId);
            task.setAction(action);
            task.setDeployTag(tag);
            task.setBranchOverride(branchOverride);
            task.setProfile(req.getProfile());
            task.setJvmOpts(req.getJvmOpts());
            task.setTriggerType("manual");
            task.setTriggerBy(operator);
            task.setStatus(needApproval ? TaskStatus.AWAITING_APPROVAL : TaskStatus.PENDING);
            prepared.add(task);
        }
        // Insert in its own transaction: any row failure rolls back the whole batch. Enqueue must happen
        // after commit — the engine's worker threads use a different database connection and cannot see
        // uncommitted rows (they re-read the task and write back the step snapshot; a missing row fails the task)
        transactionTemplate.executeWithoutResult(status -> prepared.forEach(taskRepository::insert));

        List<TaskResp> result = new ArrayList<>();
        RuntimeException submitError = null;
        for (DeployTask task : prepared) {
            if (!TaskStatus.AWAITING_APPROVAL.equals(task.getStatus())) {
                // A race window exists between the lease check above and here: another instance may just have
                // taken the same service lease. A single enqueue failure no longer aborts the batch (already
                // enqueued tasks run normally); failed tasks land in a terminal state via submitAndSettle
                try {
                    submitAndSettle(task);
                } catch (RuntimeException e) {
                    if (submitError == null) {
                        submitError = e;
                    }
                    result.add(toResp(task, true));
                    continue;
                }
            }
            auditService.record("task_create", "task", task.getId(), task.getServiceName(),
                    "server=" + sw.server().getName() + " action=" + action + " tag=" + task.getDeployTag()
                            + (TaskStatus.AWAITING_APPROVAL.equals(task.getStatus()) ? " (awaiting approval)" : ""));
            result.add(toResp(task, true));
        }
        log.info("Created {} deploy tasks, server={}, operator={}", result.size(), req.getServerId(), operator);
        if (submitError != null) {
            // The lease-acquisition failure message is specific enough (which service is busy); check the list page for the other enqueued tasks
            throw submitError;
        }
        return result;
    }

    /**
     * Enqueues the task and settles "enqueue rejected" onto the task status: on lease-acquisition failure the
     * engine only throws without changing status, so an inserted pending row would have no thread executing it
     * and would not converge until a restart reconciliation — meanwhile the list page keeps showing
     * "pending" with no visible reason
     */
    private void submitAndSettle(DeployTask task) {
        try {
            taskEngine.submit(task);
        } catch (RuntimeException e) {
            LocalDateTime now = LocalDateTime.now();
            if (taskRepository.casFailPending(task.getId(), Strings.truncate("Enqueue failed: " + e.getMessage(), Strings.ERROR_MSG_MAX), now)) {
                task.setStatus(TaskStatus.FAILED);
                task.setErrorMsg(Strings.truncate("Enqueue failed: " + e.getMessage(), Strings.ERROR_MSG_MAX));
                task.setEndTime(now);
            }
            throw e;
        }
    }

    /**
     * Whether the service pipeline contains a git_checkout step (prerequisite for branch override)
     */
    private boolean hasGitCheckoutStep(DeployService service) {
        String steps = service.getPipelineSteps();
        if (steps == null || steps.isBlank()) {
            return false;
        }
        try {
            List<PipelineStepDef> defs = objectMapper.readValue(steps,
                    new TypeReference<List<PipelineStepDef>>() { });
            return defs.stream().anyMatch(d -> "git_checkout".equals(d.getType()));
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Creates an auto-triggered task (shared by webhook/cron; returns null when the service already has a
     * running task so the caller skips)
     *
     * @param deployTag validated image tag
     * @return the submitted task; null when the same service conflicts
     */
    public DeployTask createAutoTask(DeployService service, Long serverId, String serverName,
                                     String deployTag, String triggerType, String triggerBy) {
        // Purpose guard: the default deploy target was purpose-validated when the service was saved, but
        // flipping a machine to "build-only" does not retro-fix existing services; auto-triggers must
        // re-check the current purpose or webhook/cron would deploy a service to a machine never agreed for deploys
        if (!serverManager.isTargetable(serverId)) {
            log.info("Auto-trigger skipped: target server [{}] cannot be a deploy target (disabled or build-only), service={}, trigger={}",
                    serverName, service.getName(), triggerType);
            return null;
        }
        if (leaseRepository.isOccupied(serverId, service.getName())) {
            log.info("Auto-trigger skipped: service [{}] already has a deploy task running (trigger={})",
                    service.getName(), triggerType);
            return null;
        }
        // Environment constraints: auto-triggers outside freeze periods / release windows are skipped (null return handled by the caller)
        String denied = envService.checkUpdateAllowed(serverId);
        if (denied != null) {
            log.info("Auto-trigger skipped: {} (service={}, trigger={})", denied, service.getName(), triggerType);
            return null;
        }
        DeployTask task = new DeployTask();
        task.setServerId(serverId);
        task.setServerName(serverName);
        task.setServiceId(service.getId());
        task.setServiceName(service.getName());
        task.setEnvId(envService.envIdOfServer(serverId));
        task.setAction("update");
        task.setDeployTag(deployTag);
        task.setTriggerType(triggerType);
        task.setTriggerBy(Strings.truncate(triggerBy, 64));
        // Auto-triggers honor the service/environment approval switches too; awaiting-approval tasks are enqueued after manual confirmation
        boolean needApproval = envService.envRequireApproval(serverId)
                || (service.getApprovalRequired() != null && service.getApprovalRequired() == 1);
        task.setStatus(needApproval ? TaskStatus.AWAITING_APPROVAL : TaskStatus.PENDING);
        taskRepository.insert(task);
        if (!needApproval) {
            submitAndSettle(task);
        } else {
            log.info("Auto-trigger task awaiting approval, taskId={} service={}", task.getId(), service.getName());
        }
        log.info("Auto-trigger task created, taskId={} service={} trigger={} by={} tag={}",
                task.getId(), service.getName(), triggerType, triggerBy, deployTag);
        return task;
    }

    /**
     * Rollback: without a tag, picks the service's most recent successful deploy tag.
     * The goal is "restore to that deploy's state", so besides the tag it inherits that task's profile
     */
    public TaskResp rollback(RollbackReq req) {
        DeployServerManager.ServerWithCredential sw = requireTargetServer(req.getServerId());
        DeployService service = serviceRepository.selectById(req.getServiceId());
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + req.getServiceId());
        }
        String tag = req.getDeployTag();
        DeployTask source;
        if (tag == null || tag.isBlank()) {
            source = taskRepository.findLastSuccess(req.getServerId(), service.getName(), null);
            if (source == null || source.getDeployTag() == null || source.getDeployTag().isBlank()) {
                throw new IllegalStateException("No successful deploy record to roll back to");
            }
            tag = source.getDeployTag();
        } else {
            // An explicitly given tag also looks up that successful deploy for its profile; when not found
            // (e.g. the tag never deployed successfully) the current default is kept
            source = taskRepository.findLastSuccessByTag(req.getServerId(), service.getName(), tag);
        }
        CommandValidator.checkedToken(tag, "rollback target tag");
        // Mutex pre-check: rollback is still an update action, so acquiring the lease while the service is
        // deploying would certainly fail; checking first reports a readable "which service is busy" instead
        // of inserting the task just to fail it with "enqueue failed"
        if (leaseRepository.isOccupied(req.getServerId(), service.getName())) {
            throw new JenkinsBizException(JenkinsErrorCode.DEPLOY_CONFLICT,
                    "Service [" + service.getName() + "] already has a deploy task running");
        }

        DeployTask task = new DeployTask();
        task.setServerId(req.getServerId());
        task.setServerName(sw.server().getName());
        task.setServiceId(req.getServiceId());
        task.setServiceName(service.getName());
        // Rollback is the incident escape hatch, exempt from environment freeze periods / release windows
        task.setEnvId(envService.envIdOfServer(req.getServerId()));
        task.setAction("update");
        task.setDeployTag(tag);
        // profile decides whether compose exports SPRING_PROFILES_ACTIVE: without inheriting it the container
        // falls back to .env/the default profile — not the same configuration as the deploy that worked,
        // so the rollback could boot the wrong environment
        if (source != null) {
            task.setProfile(source.getProfile());
        }
        task.setTriggerType("rollback");
        task.setTriggerBy(operator());
        task.setStatus(TaskStatus.PENDING);
        taskRepository.insert(task);
        submitAndSettle(task);
        auditService.record("task_rollback", "task", task.getId(), service.getName(), "Rollback to " + tag);
        log.info("Rollback task created, taskId={} service={} rollback to {}", task.getId(), service.getName(), tag);
        return toResp(task, true);
    }

    /**
     * Cross-environment promotion: deploys the source environment's latest successful tag (or a given tag) to
     * the target environment.
     * <p>
     * Serial promotion chain: the target environment's promoteFrom must equal the source environment;
     * the deploy target comes from the service×environment config (t_deploy_service_env), and approval/freeze/
     * window constraints all apply per the target environment.
     */
    public TaskResp promote(PromoteReq req) {
        DeployService service = serviceRepository.selectById(req.getServiceId());
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + req.getServiceId());
        }
        if (service.getStatus() == null || service.getStatus() != 1) {
            throw new IllegalArgumentException("Service is disabled: " + service.getName());
        }
        DeployEnv fromEnv = envRepository.selectById(req.getFromEnvId());
        if (fromEnv == null) {
            throw new IllegalArgumentException("Source environment not found: " + req.getFromEnvId());
        }
        DeployEnv toEnv = envRepository.selectById(req.getToEnvId());
        if (toEnv == null) {
            throw new IllegalArgumentException("Target environment not found: " + req.getToEnvId());
        }
        if (!req.getFromEnvId().equals(toEnv.getPromoteFrom())) {
            throw new IllegalStateException("Promotion chain mismatch: environment [" + toEnv.getName() + "] can only be promoted from "
                    + (toEnv.getPromoteFrom() == null ? "any environment" : "environment ID " + toEnv.getPromoteFrom()));
        }
        LambdaQueryWrapper<DeployServiceEnv> cfgWrapper = new LambdaQueryWrapper<>();
        cfgWrapper.eq(DeployServiceEnv::getServiceId, req.getServiceId())
                .eq(DeployServiceEnv::getEnvId, req.getToEnvId());
        DeployServiceEnv serviceEnv = serviceEnvRepository.selectOne(cfgWrapper);
        if (serviceEnv == null) {
            throw new IllegalStateException("Service [" + service.getName() + "] has no deploy config for target environment [" + toEnv.getName() + "]");
        }
        DeployServerManager.ServerWithCredential sw = requireTargetServer(serviceEnv.getServerId());

        String tag = req.getDeployTag();
        if (tag == null || tag.isBlank()) {
            LambdaQueryWrapper<DeployTask> lastWrapper = new LambdaQueryWrapper<>();
            lastWrapper.eq(DeployTask::getEnvId, req.getFromEnvId())
                    .eq(DeployTask::getServiceId, req.getServiceId())
                    .eq(DeployTask::getStatus, TaskStatus.SUCCESS)
                    .isNotNull(DeployTask::getDeployTag)
                    .orderByDesc(DeployTask::getId)
                    .last("LIMIT 1");
            DeployTask lastSuccess = taskRepository.selectOne(lastWrapper);
            if (lastSuccess == null || lastSuccess.getDeployTag() == null || lastSuccess.getDeployTag().isBlank()) {
                throw new IllegalStateException("Source environment [" + fromEnv.getName() + "] has no successful deploy tag to promote");
            }
            tag = lastSuccess.getDeployTag();
        }
        CommandValidator.checkedToken(tag, "promotion target tag");

        String denied = envService.checkUpdateAllowed(serviceEnv.getServerId());
        if (denied != null) {
            throw new IllegalStateException(denied);
        }
        if (leaseRepository.isOccupied(serviceEnv.getServerId(), service.getName())) {
            throw new IllegalStateException("Service [" + service.getName() + "] already has a deploy task running");
        }

        boolean needApproval = envService.envRequireApproval(serviceEnv.getServerId())
                || (service.getApprovalRequired() != null && service.getApprovalRequired() == 1);
        DeployTask task = new DeployTask();
        task.setServerId(serviceEnv.getServerId());
        task.setServerName(sw.server().getName());
        task.setServiceId(service.getId());
        task.setServiceName(service.getName());
        task.setEnvId(toEnv.getId());
        task.setAction("update");
        task.setDeployTag(tag);
        task.setProfile(serviceEnv.getProfile());
        task.setTriggerType("promote");
        task.setTriggerBy(operator());
        task.setStatus(needApproval ? TaskStatus.AWAITING_APPROVAL : TaskStatus.PENDING);
        taskRepository.insert(task);
        if (!needApproval) {
            submitAndSettle(task);
        }
        auditService.record("task_promote", "task", task.getId(), service.getName(),
                fromEnv.getName() + " → " + toEnv.getName() + " tag=" + tag
                        + (needApproval ? " (awaiting approval)" : ""));
        log.info("Promotion task created, taskId={} service={} {} → {} tag={} operator={}",
                task.getId(), service.getName(), fromEnv.getCode(), toEnv.getCode(), tag, operator());
        return toResp(task, true);
    }

    /**
     * Resume from breakpoint: creates a new task from a failed/interrupted task's step snapshot, skipping the
     * original task's succeeded steps
     */
    public TaskResp retry(Long id) {
        DeployTask origin = mustGet(id);
        if (!TaskStatus.FAILED.equals(origin.getStatus()) && !TaskStatus.INTERRUPTED.equals(origin.getStatus())) {
            throw new IllegalStateException("Only failed or interrupted tasks support resume");
        }
        if (leaseRepository.isOccupied(origin.getServerId(), origin.getServiceName())) {
            throw new IllegalStateException("Service [" + origin.getServiceName() + "] already has a deploy task running");
        }
        DeployTask task = new DeployTask();
        task.setServerId(origin.getServerId());
        task.setServerName(origin.getServerName());
        task.setServiceId(origin.getServiceId());
        task.setServiceName(origin.getServiceName());
        task.setEnvId(origin.getEnvId());
        task.setAction(origin.getAction());
        task.setDeployTag(origin.getDeployTag());
        task.setProfile(origin.getProfile());
        task.setJvmOpts(origin.getJvmOpts());
        task.setTriggerType("retry");
        task.setTriggerBy(operator());
        task.setRetryFromTaskId(origin.getId());
        task.setStatus(TaskStatus.PENDING);
        taskRepository.insert(task);
        submitAndSettle(task);
        auditService.record("task_retry", "task", task.getId(), origin.getServiceName(),
                "Resumed from failed task #" + origin.getId());
        log.info("Resume task created, taskId={} origin={} service={}", task.getId(), origin.getId(), origin.getServiceName());
        return toResp(task, true);
    }

    /**
     * Approve: an awaiting-approval task enters the pending queue;
     * a task paused at a step gate (with a steps snapshot) re-enqueues with itself as the resume source.
     * Awaiting-approval → pending goes through a status CAS: on duplicate clicks, batch approvals containing
     * duplicate ids, or multiple instances approving the same task, exactly one caller wins the enqueue right
     * and the others get "already handled by another approval" instead of a double enqueue
     */
    public TaskResp approve(Long id) {
        DeployTask task = mustGet(id);
        if (!TaskStatus.AWAITING_APPROVAL.equals(task.getStatus())) {
            throw new IllegalStateException("Task is not awaiting approval");
        }
        if (leaseRepository.isOccupied(task.getServerId(), task.getServiceName())) {
            throw new IllegalStateException("Service [" + task.getServiceName() + "] already has a deploy task running; cannot approve");
        }
        // Step-gate resume: an existing steps snapshot means the task paused at a manualConfirm step; setting
        // retryFromTaskId to itself and re-entering the engine skips succeeded steps and passes the gate
        boolean gateResume = task.getStepsSnapshot() != null && !task.getStepsSnapshot().isBlank();
        if (!taskRepository.casApprove(id, gateResume ? id : null)) {
            throw new IllegalStateException("Task was already handled by another approval; refresh to see the current state");
        }
        task.setStatus(TaskStatus.PENDING);
        if (gateResume) {
            task.setRetryFromTaskId(id);
            task.setErrorMsg(null);
        }
        try {
            taskEngine.submit(task);
        } catch (RuntimeException e) {
            // When the lease is lost to a concurrent task the engine only throws without landing a status;
            // revert to awaiting-approval for a human to retry rather than leaving the task stuck in pending
            // until watchdog timeout (the thread-pool-saturated path already lands failed in the engine, so the
            // revert is a harmless no-op there)
            taskRepository.casBackToAwaitingApproval(id);
            throw e;
        }
        if (gateResume) {
            auditService.record("task_approve", "task", task.getId(), task.getServiceName(),
                    "Step " + task.getRetryFromStepNo() + " gate approved, resuming, operator=" + operator());
            log.info("Task gate approved and resumed, taskId={} stepNo={} operator={}",
                    task.getId(), task.getRetryFromStepNo(), operator());
        } else {
            auditService.record("task_approve", "task", task.getId(), task.getServiceName(),
                    "Approved, operator=" + operator());
            log.info("Task approved and enqueued, taskId={} operator={}", task.getId(), operator());
        }
        return toResp(task, true);
    }

    /**
     * Reject: an awaiting-approval task goes straight to canceled
     */
    public TaskResp reject(RejectReq req) {
        DeployTask task = mustGet(req.getId());
        if (!TaskStatus.AWAITING_APPROVAL.equals(task.getStatus())) {
            throw new IllegalStateException("Task is not awaiting approval");
        }
        String reason = req.getReason() == null || req.getReason().isBlank()
                ? "Rejected by approval" : "Rejected by approval: " + req.getReason();
        LocalDateTime endedAt = LocalDateTime.now();
        if (!taskRepository.casReject(req.getId(), Strings.truncate(reason, Strings.ERROR_MSG_MAX), endedAt)) {
            throw new IllegalStateException("Task was already handled by another approval; refresh to see the current state");
        }
        task.setStatus(TaskStatus.CANCELED);
        task.setErrorMsg(Strings.truncate(reason, Strings.ERROR_MSG_MAX));
        task.setEndTime(endedAt);
        auditService.record("task_reject", "task", task.getId(), task.getServiceName(),
                reason + ", operator=" + operator());
        log.info("Task rejected, taskId={} reason={}", task.getId(), reason);
        return toResp(task, true);
    }

    /**
     * Deploy history tags (rollback dropdown): deduplicated tags of the last 50 successful deploys
     */
    public List<String> historyTags(Long serverId, Long serviceId) {
        DeployService service = serviceRepository.selectById(serviceId);
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + serviceId);
        }
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTask::getServerId, serverId)
               .eq(DeployTask::getServiceName, service.getName())
               .eq(DeployTask::getStatus, TaskStatus.SUCCESS)
               .isNotNull(DeployTask::getDeployTag)
               .orderByDesc(DeployTask::getEndTime)
               .last("LIMIT 50");
        List<String> tags = new ArrayList<>();
        for (DeployTask task : taskRepository.selectList(wrapper)) {
            String tag = task.getDeployTag();
            if (tag != null && !tag.isBlank() && !tags.contains(tag)) {
                tags.add(tag);
            }
        }
        return tags;
    }

    /**
     * Version timeline: the latest 100 successful deploys of a server+service (diff/rollback entry)
     */
    public List<VersionTimelineResp> versionTimeline(Long serverId, Long serviceId) {
        DeployService service = serviceRepository.selectById(serviceId);
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + serviceId);
        }
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployTask::getServerId, serverId)
               .eq(DeployTask::getServiceName, service.getName())
               .eq(DeployTask::getStatus, TaskStatus.SUCCESS)
               .isNotNull(DeployTask::getDeployTag)
               .orderByDesc(DeployTask::getEndTime)
               .last("LIMIT 100");
        return taskRepository.selectList(wrapper).stream()
                .filter(t -> t.getDeployTag() != null && !t.getDeployTag().isBlank())
                .map(this::toTimeline)
                .toList();
    }

    /**
     * Version diff: reads both tasks' step snapshots (sensitive fields in config are enc: ciphertext, plaintext never returned)
     */
    public VersionDiffResp versionDiff(VersionDiffReq req) {
        if (req.getLeftTaskId().equals(req.getRightTaskId())) {
            throw new IllegalArgumentException("Cannot diff against itself");
        }
        return VersionDiffResp.builder()
                .left(toSnapshot(mustGet(req.getLeftTaskId())))
                .right(toSnapshot(mustGet(req.getRightTaskId())))
                .build();
    }

    private VersionTimelineResp toTimeline(DeployTask task) {
        return VersionTimelineResp.builder()
                .taskId(task.getId())
                .tag(task.getDeployTag())
                .profile(task.getProfile())
                .triggerType(task.getTriggerType())
                .triggerBy(task.getTriggerBy())
                .endTime(task.getEndTime() == null ? null : task.getEndTime().format(FMT))
                .costMs(task.getCostMs())
                .build();
    }

    private VersionDiffResp.VersionSnapshot toSnapshot(DeployTask task) {
        List<VersionDiffResp.StepSnapshot> steps = new ArrayList<>();
        if (task.getStepsSnapshot() != null && !task.getStepsSnapshot().isBlank()) {
            try {
                List<PipelineStepDef> defs = objectMapper.readValue(
                        task.getStepsSnapshot(), new TypeReference<List<PipelineStepDef>>() {});
                for (int i = 0; i < defs.size(); i++) {
                    PipelineStepDef def = defs.get(i);
                    steps.add(VersionDiffResp.StepSnapshot.builder()
                            .stepNo(i + 1)
                            .type(def.getType())
                            .name(def.getName())
                            .config(def.getConfig())
                            .condition(def.getCondition())
                            .continueOnError(def.getContinueOnError())
                            .manualConfirm(def.getManualConfirm())
                            .build());
                }
            } catch (Exception e) {
                log.warn("Failed to parse step snapshot, taskId={}", task.getId(), e);
            }
        }
        return VersionDiffResp.VersionSnapshot.builder()
                .taskId(task.getId())
                .tag(task.getDeployTag())
                .profile(task.getProfile())
                .triggerType(task.getTriggerType())
                .triggerBy(task.getTriggerBy())
                .endTime(task.getEndTime() == null ? null : task.getEndTime().format(FMT))
                .steps(steps)
                .build();
    }

    /**
     * Disk scan (read-only preview): returns a structured list of reclaimable images + docker system df summary;
     * deletes nothing and writes no audit entry.
     * <p>
     * Per-image fields: id/repository/tag/reference/size/created/dangling/inUse.
     * inUse is derived from the image names/IDs referenced by {@code docker ps -a} (when one ID carries several
     * tags, any referenced tag marks the whole image as in use); the frontend disables those checkboxes to
     * prevent deleting images that running/stopped containers depend on.
     * <p>
     * Runs on the platform host (LocalCommandRunner) when serverId is null or points at the built-in local
     * record; remote build machines run over SSH
     */
    public Map<String, Object> scanDisk(Long serverId) {
        DiskCtx ctx = prepareDiskCtx(serverId);
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("head", ctx.head());

        List<String> dfLines = new ArrayList<>();
        int dfExit = exec(ctx, "docker system df", dfLines);
        StringBuilder summary = new StringBuilder(String.join("\n", dfLines));
        if (dfExit != 0) {
            summary.append("\n(exit code ").append(dfExit).append(")");
        }
        result.put("summary", summary.toString());

        // --format uses # as separator with no spaces/quotes: compatible with Git Bash (# is not a comment when
        // not word-initial, {} without commas/ranges does not brace-expand) and cmd.exe
        List<String> imageLines = new ArrayList<>();
        int imgExit = exec(ctx,
                "docker images --format={{.ID}}#{{.Repository}}#{{.Tag}}#{{.Size}}#{{.CreatedSince}}",
                imageLines);
        List<String> psLines = new ArrayList<>();
        exec(ctx, "docker ps -a --format={{.Image}}", psLines);
        result.put("images", parseImages(imageLines, psLines));
        if (imgExit != 0) {
            result.put("error", "Failed to list images (exit code " + imgExit + ")");
        }
        return result;
    }

    /**
     * Selective disk cleanup: docker rmi each image ID checked in the frontend (non-forced; images held by
     * containers fail with the reason returned), optionally plus {@code docker image prune -af} (one-click
     * cleanup of all unused) and {@code docker builder prune -f} (build cache).
     * Returns the removed count, failed details and raw output, and writes an audit entry
     */
    public Map<String, Object> cleanupImages(Long serverId, List<String> imageIds,
                                             boolean cleanCache, boolean pruneUnused) {
        DiskCtx ctx = prepareDiskCtx(serverId);
        StringBuilder out = new StringBuilder();
        List<Map<String, Object>> failed = new ArrayList<>();
        int removed = 0;
        if (imageIds != null) {
            for (String rawId : imageIds) {
                String id = sanitizeImageId(rawId);
                if (id == null) {
                    failed.add(failItem(rawId, "Invalid image ID, skipped"));
                    continue;
                }
                List<String> lines = new ArrayList<>();
                int exit = exec(ctx, "docker rmi " + id, lines);
                if (exit == 0) {
                    removed += 1;
                } else {
                    String msg = String.join("\n", lines);
                    failed.add(failItem(id, msg.isEmpty() ? "Delete failed (exit code " + exit + ")" : msg));
                }
            }
        }
        if (pruneUnused) {
            appendCommand(out, ctx, "docker image prune -af");
        }
        if (cleanCache) {
            appendCommand(out, ctx, "docker builder prune -f");
        }

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("head", ctx.head());
        result.put("removed", removed);
        result.put("failed", failed);
        result.put("output", out.toString());
        auditService.record("disk_cleanup", "server", serverId, "Build machine disk cleanup",
                "Selective cleanup: removed " + removed + " images" + (pruneUnused ? ", pruned unused" : "")
                        + (cleanCache ? ", cleaned build cache" : "")
                        + " @ " + (serverId == null ? "platform host" : String.valueOf(serverId)));
        log.info("Build machine disk cleanup executed: serverId={}, images removed={}, operator={}", serverId, removed, operator());
        return result;
    }

    /** Resolves the execution context for scan/cleanup: validates purpose, prepares the SSH/local executor and the display header */
    private DiskCtx prepareDiskCtx(Long serverId) {
        boolean toRemote = serverId != null && !serverManager.isLocal(serverId);
        // Cleanup commands target build caches and are allowed on build machines only: running prune on a pure
        // deploy target would also remove images that rollback versions depend on, and the deploy-target page
        // gives no "this is a build machine" hint
        if (toRemote && !serverManager.isBuildable(serverId)) {
            throw new IllegalArgumentException("Disk cleanup is only allowed on servers whose purpose is build or both: " + serverId);
        }
        DeployServerManager.ServerWithCredential sw = toRemote ? requireEnabledServer(serverId) : null;
        LocalCommandRunner runner = toRemote ? null : new LocalCommandRunner();
        String head;
        if (toRemote) {
            head = "Build machine: " + sw.server().getName() + " (" + sw.server().getHost() + ", via SSH)";
        } else {
            String shell = LocalShell.shell();
            head = "Build machine shell: " + (shell == null ? "cmd.exe" : shell)
                    + " (platform " + System.getProperty("os.name") + ")";
        }
        return new DiskCtx(toRemote, sw, runner, head);
    }

    /** Runs one command collecting output line by line and returns the exit code; on exception records -1 and writes the error into lines */
    private int exec(DiskCtx ctx, String command, List<String> lines) {
        try {
            return ctx.toRemote()
                    ? sshExecutor.executeOnce(ctx.sw().server(), ctx.sw().plainCredential(), command, lines::add)
                    : ctx.runner().run(command, lines::add);
        } catch (Exception e) {
            lines.add("Failed: " + e.getMessage());
            return -1;
        }
    }

    /** Runs a cleanup command and appends "$ command + output + exit code" to the result text */
    private void appendCommand(StringBuilder out, DiskCtx ctx, String command) {
        List<String> lines = new ArrayList<>();
        int exit = exec(ctx, command, lines);
        out.append("$ ").append(command).append("\n").append(String.join("\n", lines));
        if (exit != 0) {
            out.append("\n(exit code ").append(exit).append(")");
        }
        out.append("\n\n");
    }

    /** Parses docker images / docker ps output into an image list with in-use/dangling flags (tags of one ID share the in-use state) */
    private List<Map<String, Object>> parseImages(List<String> imageLines, List<String> psLines) {
        Set<String> used = new HashSet<>();
        for (String line : psLines) {
            String v = line.trim();
            if (!v.isEmpty()) {
                used.add(v);
            }
        }
        List<String[]> rows = new ArrayList<>();
        for (String line : imageLines) {
            String s = line.trim();
            if (s.isEmpty()) {
                continue;
            }
            String[] p = s.split("#", -1);
            if (p.length < 5) {
                continue;
            }
            rows.add(p);
        }
        // Compute the "in use" image ID set first: any tag/name/ID hit in container references marks the whole image as in use
        Set<String> usedIds = new HashSet<>();
        for (String[] p : rows) {
            String id = p[0];
            String repository = normalizeNone(p[1]);
            String tag = normalizeNone(p[2]);
            boolean hit = used.contains(id)
                    || (!"<none>".equals(repository) && used.contains(repository + ":" + tag))
                    || (!"<none>".equals(repository) && used.contains(repository));
            if (hit) {
                usedIds.add(id);
            }
        }
        List<Map<String, Object>> images = new ArrayList<>();
        for (String[] p : rows) {
            String id = p[0];
            String repository = normalizeNone(p[1]);
            String tag = normalizeNone(p[2]);
            boolean dangling = "<none>".equals(repository) || "<none>".equals(tag);
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", id);
            m.put("repository", repository);
            m.put("tag", tag);
            m.put("reference", repository + ":" + tag);
            m.put("size", p[3]);
            m.put("created", p[4]);
            m.put("dangling", dangling);
            m.put("inUse", usedIds.contains(id));
            images.add(m);
        }
        return images;
    }

    /** docker prints <none> for a dangling image's Repository/Tag; empty strings are normalized to <none> too */
    private static String normalizeNone(String value) {
        return value == null || value.isEmpty() ? "<none>" : value;
    }

    /** Image ID whitelist: hex short/long IDs or sha256:-prefixed only; rejects any shell metacharacter to prevent command injection */
    private static String sanitizeImageId(String raw) {
        if (raw == null) {
            return null;
        }
        String v = raw.trim();
        return v.matches("(?i)^(sha256:)?[0-9a-f]{12,64}$") ? v : null;
    }

    private static Map<String, Object> failItem(String id, String reason) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", id);
        m.put("reason", reason);
        return m;
    }

    /** Execution context for disk scan/cleanup: remote SSH or platform host, with a display header */
    private record DiskCtx(boolean toRemote, DeployServerManager.ServerWithCredential sw,
                           LocalCommandRunner runner, String head) {
    }

    /**
     * Paged task query
     */
    public PageInfo<TaskResp> page(TaskListReq req) {
        int pageNum = req.getPageNum() == null ? 1 : req.getPageNum();
        int pageSize = req.getPageSize() == null ? 10 : req.getPageSize();
        Page<DeployTask> page = new Page<>(pageNum, pageSize);
        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(req.getServerId() != null, DeployTask::getServerId, req.getServerId())
               .eq(req.getServiceId() != null, DeployTask::getServiceId, req.getServiceId())
               .like(req.getServiceName() != null && !req.getServiceName().isBlank(),
                       DeployTask::getServiceName, req.getServiceName())
               .eq(req.getStatus() != null && !req.getStatus().isBlank(), DeployTask::getStatus, req.getStatus())
               .eq(req.getTriggerType() != null && !req.getTriggerType().isBlank(),
                       DeployTask::getTriggerType, req.getTriggerType())
               .eq(req.getEnvId() != null && req.getEnvId() > 0, DeployTask::getEnvId, req.getEnvId())
               .isNull(req.getEnvId() != null && req.getEnvId() == 0, DeployTask::getEnvId)
               .ge(req.getBeginTime() != null, DeployTask::getCreatedAt, toTime(req.getBeginTime()))
               .le(req.getEndTime() != null, DeployTask::getCreatedAt, toTime(req.getEndTime()))
               .orderByDesc(DeployTask::getId);
        Page<DeployTask> resultPage = taskRepository.selectPage(page, wrapper);
        return PageInfo.<TaskResp>builder()
                .pageNum(pageNum)
                .pageSize(pageSize)
                .total(resultPage.getTotal())
                .list(toRespListWithActiveSteps(resultPage.getRecords()))
                .build();
    }

    /**
     * List-page batch conversion: backfills step statuses for active and failed tasks only (one IN query, no N+1)
     * <p>
     * Active tasks power the inline mini progress; failed tasks power the status tag tooltip with the failed
     * step and reason; succeeded/canceled tasks need no steps in the list and are left empty to shrink the response
     */
    private List<TaskResp> toRespListWithActiveSteps(List<DeployTask> tasks) {
        List<Long> needStepIds = tasks.stream()
                .filter(task -> TaskStatus.PENDING.equals(task.getStatus())
                        || TaskStatus.RUNNING.equals(task.getStatus())
                        || TaskStatus.AWAITING_APPROVAL.equals(task.getStatus())
                        || TaskStatus.FAILED.equals(task.getStatus())
                        // Interrupted tasks' finalization reason is equally worth showing in the inline tooltip (which instance was lost)
                        || TaskStatus.INTERRUPTED.equals(task.getStatus()))
                .map(DeployTask::getId)
                .toList();
        Map<Long, List<TaskStepResp>> stepsByTask = new HashMap<>();
        if (!needStepIds.isEmpty()) {
            for (DeployTaskStep step : taskStepRepository.findByTaskIds(needStepIds)) {
                stepsByTask.computeIfAbsent(step.getTaskId(), key -> new ArrayList<>())
                        .add(PipelineFlow.toResp(step));
            }
        }
        return tasks.stream().map(task -> {
            TaskResp resp = toResp(task);
            List<TaskStepResp> steps = stepsByTask.get(task.getId());
            if (steps != null) {
                steps.sort(java.util.Comparator.comparingInt(TaskStepResp::getStepNo));
                resp.setSteps(steps);
            }
            return resp;
        }).toList();
    }

    /**
     * Task detail (with step statuses)
     */
    public TaskResp detail(Long id) {
        return toResp(mustGet(id), true);
    }

    /**
     * Task step status list (data source for the step progress bar/history replay)
     */
    public List<TaskStepResp> listSteps(Long taskId) {
        mustGet(taskId);
        return taskStepRepository.findByTaskId(taskId).stream()
                .map(PipelineFlow::toResp)
                .toList();
    }

    /**
     * Cancels a task. In multi-instance setups the request may land on a non-owner instance: tasks on this
     * instance are interrupted immediately; tasks on other instances go through the lease cancel flag, polled
     * and executed by the owner instance (at most one watchdog cycle of delay); lease-less leftovers land on
     * canceled directly
     */
    public void cancel(Long id) {
        DeployTask task = mustGet(id);
        if (!TaskStatus.PENDING.equals(task.getStatus()) && !TaskStatus.RUNNING.equals(task.getStatus())) {
            throw new IllegalStateException("Task already finished; cannot cancel");
        }
        if (!taskEngine.cancel(id)) {
            throw new IllegalStateException("Task is not running on this instance; cannot cancel");
        }
    }

    /**
     * Batch cancel: validates status one by one; a single failure does not block the rest; returns success/skip counts
     */
    public BatchResultResp batchCancel(TaskBatchReq req) {
        return runBatch(req.getIds(), "cancel", this::cancel);
    }

    /**
     * Batch approve: applies only to awaiting-approval tasks, enqueues one by one; a single failure does not block the rest
     */
    public BatchResultResp batchApprove(TaskBatchReq req) {
        return runBatch(req.getIds(), "approve", id -> approve(id));
    }

    /**
     * Common batch skeleton: dedupes then invokes the action one by one, catching exceptions as skips, and
     * aggregates counts and details
     */
    private BatchResultResp runBatch(List<Long> ids, String actionName, java.util.function.Consumer<Long> action) {
        List<Long> distinct = ids.stream().filter(java.util.Objects::nonNull).distinct().toList();
        int success = 0;
        List<BatchResultResp.BatchItem> items = new ArrayList<>();
        for (Long id : distinct) {
            try {
                action.accept(id);
                success += 1;
                items.add(BatchResultResp.BatchItem.builder().id(id).ok(true).build());
            } catch (Exception e) {
                String reason = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
                items.add(BatchResultResp.BatchItem.builder().id(id).ok(false).reason(reason).build());
                log.warn("Batch {} skipped taskId={} reason={}", actionName, id, reason);
            }
        }
        BatchResultResp resp = BatchResultResp.builder()
                .total(distinct.size())
                .success(success)
                .skipped(distinct.size() - success)
                .items(items)
                .build();
        log.info("Batch {} finished total={} success={} skipped={} operator={}",
                actionName, resp.getTotal(), resp.getSuccess(), resp.getSkipped(), operator());
        return resp;
    }

    /**
     * Task log query (supports fromLine incremental fetching, up to LOG_QUERY_LIMIT lines per call)
     */
    public List<TaskLogResp> listLogs(TaskLogReq req) {
        int fromLine = safeFromLine(req.getFromLine());
        return fetchLogs(req.getTaskId(), fromLine, LOG_QUERY_LIMIT).stream().map(this::toLogResp).toList();
    }

    /**
     * Subscribes to the task log SSE stream
     *
     * @param fromLine replays only history after this line number (the frontend passes the max line it received
     *                 on reconnect); null or 0 means from the beginning
     */
    public SseEmitter streamLogs(Long taskId, Integer fromLine) {
        DeployTask task = mustGet(taskId);
        boolean finished = TaskStatus.SUCCESS.equals(task.getStatus()) || TaskStatus.FAILED.equals(task.getStatus())
                || TaskStatus.CANCELED.equals(task.getStatus()) || TaskStatus.INTERRUPTED.equals(task.getStatus());
        List<DeployTaskLog> history = fetchLogs(taskId, safeFromLine(fromLine), SSE_REPLAY_LIMIT);
        return logStreamService.subscribe(taskId, history, finished ? task.getStatus() : null);
    }

    /**
     * Bounded history-log fetch: when lines after fromLine exceed the limit, only the last limit lines are
     * taken, with an omission notice line (lineNo=0) prepended (line numbers start at 1 and are unique per task,
     * so 0 never collides with real logs; the frontend dedupes/sorts by lineNo — the notice naturally stays on
     * top and reconnects never accumulate duplicates)
     */
    private List<DeployTaskLog> fetchLogs(Long taskId, int fromLine, int limit) {
        long pending = taskLogRepository.countAfter(taskId, fromLine);
        if (pending <= limit) {
            return taskLogRepository.findFromLine(taskId, fromLine, limit);
        }
        // Lines after fromLine already exceed the cap, so the last limit lines are necessarily all after
        // fromLine — no old lines replayed
        List<DeployTaskLog> rows = new ArrayList<>(taskLogRepository.findTail(taskId, limit));
        rows.add(0, omittedNotice(taskId, pending - limit, limit));
        return rows;
    }

    private DeployTaskLog omittedNotice(Long taskId, long omitted, int limit) {
        DeployTaskLog notice = new DeployTaskLog();
        notice.setTaskId(taskId);
        notice.setLineNo(0);
        notice.setContent("[The earlier " + omitted + " log lines are not included in this response (per-call limit "
                + limit + " lines)]");
        return notice;
    }

    private int safeFromLine(Integer fromLine) {
        return fromLine == null || fromLine < 0 ? 0 : fromLine;
    }

    /**
     * Dashboard stats: today's tasks, window trend, success rate, average duration, top-5 failed services
     * <p>
     * Aggregates only the [today midnight back days-1 days] window to avoid full-table scans; active/awaiting
     * approval are full queries
     *
     * @param days stat window in days (today included), minimum 1
     */
    public Map<String, Object> stats(int days) {
        int window = Math.max(1, days);
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime todayStart = now.toLocalDate().atStartOfDay();
        LocalDateTime windowStart = now.toLocalDate().minusDays(window - 1L).atStartOfDay();
        List<DeployTask> windowTasks = taskRepository.findSince(windowStart);
        List<DeployTask> activeTasks = taskRepository.findActive();

        long todayTotal = countTasks(windowTasks, todayStart, null, null);
        long todaySuccess = countTasks(windowTasks, todayStart, null, TaskStatus.SUCCESS);
        long todayFailed = countTasks(windowTasks, todayStart, null, TaskStatus.FAILED);
        long active = activeTasks.stream()
                .filter(task -> TaskStatus.PENDING.equals(task.getStatus()) || TaskStatus.RUNNING.equals(task.getStatus()))
                .count();
        long pendingApproval = activeTasks.stream()
                .filter(task -> TaskStatus.AWAITING_APPROVAL.equals(task.getStatus()))
                .count();

        long windowSuccess = windowTasks.stream().filter(task -> TaskStatus.SUCCESS.equals(task.getStatus())).count();
        long windowFailed = windowTasks.stream().filter(task -> TaskStatus.FAILED.equals(task.getStatus())).count();
        double successRate = windowSuccess + windowFailed == 0 ? 0
                : Math.round(windowSuccess * 1000.0 / (windowSuccess + windowFailed)) / 10.0;
        long avgCostMs = (long) windowTasks.stream()
                .filter(task -> TaskStatus.SUCCESS.equals(task.getStatus()))
                .map(DeployTask::getCostMs)
                .filter(cost -> cost != null && cost > 0)
                .mapToLong(Long::longValue)
                .average()
                .orElse(0);

        List<Map<String, Object>> trend = new ArrayList<>();
        for (int i = window - 1; i >= 0; i--) {
            LocalDate date = now.toLocalDate().minusDays(i);
            LocalDateTime dayStart = date.atStartOfDay();
            LocalDateTime dayEnd = date.plusDays(1).atStartOfDay();
            Map<String, Object> point = new LinkedHashMap<>();
            point.put("date", date.toString());
            point.put(TaskStatus.SUCCESS, countTasks(windowTasks, dayStart, dayEnd, TaskStatus.SUCCESS));
            point.put(TaskStatus.FAILED, countTasks(windowTasks, dayStart, dayEnd, TaskStatus.FAILED));
            trend.add(point);
        }

        Map<String, Long> failedCount = windowTasks.stream()
                .filter(task -> TaskStatus.FAILED.equals(task.getStatus()) && task.getServiceName() != null)
                .collect(Collectors.groupingBy(DeployTask::getServiceName, Collectors.counting()));
        List<Map<String, Object>> topFailed = failedCount.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(5)
                .map(entry -> {
                    Map<String, Object> item = new LinkedHashMap<>();
                    item.put("serviceName", entry.getKey());
                    item.put(TaskStatus.FAILED, entry.getValue());
                    return item;
                })
                .collect(Collectors.toList());

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("todayTotal", todayTotal);
        result.put("todaySuccess", todaySuccess);
        result.put("todayFailed", todayFailed);
        result.put("active", active);
        result.put("pendingApproval", pendingApproval);
        result.put("successRate", successRate);
        result.put("avgCostMs", avgCostMs);
        result.put("trend", trend);
        result.put("topFailedServices", topFailed);
        return result;
    }

    /**
     * Task count within the stat window
     *
     * @param status when null, all statuses are counted
     */
    private long countTasks(List<DeployTask> tasks, LocalDateTime begin, LocalDateTime end, String status) {
        return tasks.stream()
                .filter(task -> task.getCreatedAt() != null && !task.getCreatedAt().isBefore(begin))
                .filter(task -> end == null || task.getCreatedAt().isBefore(end))
                .filter(task -> status == null || status.equals(task.getStatus()))
                .count();
    }

    /**
     * Pre-deployment preflight: read-only checks against the target environment, changing no state
     * <p>
     * Remote items are merged into a single SSH session to keep preflight fast (no per-item connections); when
     * SSH is unavailable, remote items are uniformly marked failed
     */
    public Map<String, Object> preflight(Long serverId, List<Long> serviceIds) {
        List<Map<String, Object>> items = new ArrayList<>();
        boolean local = serverManager.isLocal(serverId);
        DeployServer server = local ? serverManager.loadServer(serverId)
                : serverManager.loadWithCredential(serverId).server();
        if (server == null) {
            items.add(preflightItem("server", null, "Server", false, "Target server not found"));
            return preflightResult(items);
        }
        boolean serverEnabled = server.getStatus() != null && server.getStatus() == 1;
        items.add(preflightItem("server", null, "Server", serverEnabled,
                serverEnabled ? (local ? "Platform host" : server.getHost()) : "Server is disabled"));

        List<DeployService> services = new ArrayList<>();
        for (Long serviceId : serviceIds) {
            DeployService service = serviceRepository.selectById(serviceId);
            if (service == null) {
                items.add(preflightItem("service", null, "Service", false, "Service not found: " + serviceId));
                continue;
            }
            services.add(service);
            boolean enabled = service.getStatus() != null && service.getStatus() == 1;
            items.add(preflightItem("service", service.getName(), "Service", enabled,
                    enabled ? "Enabled" : "Service is disabled"));
            boolean occupied = leaseRepository.isOccupied(serverId, service.getName());
            items.add(preflightItem("conflict", service.getName(), "Mutex check", !occupied,
                    occupied ? "deploy task already running" : "no running deploy task"));
        }

        // Build-machine workspace probes: those on the same machine as the preflight main session are merged into
        // the main command; others each get their own session per build machine
        List<WorkspaceProbe> probes = collectWorkspaceProbes(services);
        String mainHost = local ? PLATFORM_HOST : SERVER_HOST_PREFIX + serverId;
        List<WorkspaceProbe> mergedProbes = probes.stream()
                .filter(probe -> probe.hostKey().equals(mainHost))
                .toList();
        Map<String, List<WorkspaceProbe>> extraProbeGroups = probes.stream()
                .filter(probe -> !probe.hostKey().equals(mainHost))
                .collect(Collectors.groupingBy(WorkspaceProbe::hostKey, LinkedHashMap::new, Collectors.toList()));

        Map<String, String> remote = new LinkedHashMap<>();
        boolean execOk;
        String execMsg;
        try {
            if (local && LocalShell.isCmdMode()) {
                // Windows without Git Bash falls back to cmd.exe: POSIX preflight commands (echo $(...), test -d,
                // df) cannot run. Fail fast with an actionable hint instead of a bare "exit code 2" nobody can
                // debug; no cmd-native preflight compatibility either — preflight would pass but pipeline steps
                // (compose_deploy etc.) would still fail under cmd, which only misleads
                throw new IllegalStateException("This host is Windows and Git Bash was not found (commands are "
                        + "currently executed by cmd.exe); local preflight/deploy commands are POSIX syntax and "
                        + "cannot run. Install Git for Windows, or set the DEPLOY_SHELL environment variable to "
                        + "bash.exe, then retry");
            }
            StringBuilder output = new StringBuilder();
            int exit = execOnTarget(serverId, server, buildPreflightCommand(services, mergedProbes),
                    line -> output.append(line).append('\n'));
            execOk = exit == 0;
            execMsg = execOk ? (local ? "Local execution OK" : "Connection OK")
                    : "Command exit code " + exit + failureOutput(output.toString());
            parseKeyValue(output.toString(), remote);
            // The disk block outputs raw df text remotely only; parsing and backfill happen locally (no reliance
            // on remote awk)
            for (DeployService service : services) {
                remote.put("disk:" + service.getName(),
                        String.valueOf(parseDiskFreeKb(output.toString(), service.getName())));
            }
        } catch (Exception e) {
            execOk = false;
            execMsg = local ? "Local execution failed: " + e.getMessage() : "Connection failed: " + e.getMessage();
        }
        items.add(preflightItem(local ? "localExec" : "ssh", null, local ? "Local execution" : "SSH connection", execOk, execMsg));

        if (execOk) {
            // The identity the probe ran as decides the wording: a socket-permission failure is fixed by adding
            // that user to the docker group, and the platform host has no SSH user to name
            String runUser = local ? null : server.getSshUser();
            String dockerCli = remote.getOrDefault("docker_cli", "");
            String docker = remote.getOrDefault("docker", "").trim();
            boolean dockerOk = !docker.isEmpty() && !"missing".equals(docker);
            items.add(preflightItem("docker", null, "Docker", dockerOk, dockerOk ? "Version " + docker
                    : dockerDownMessage(dockerCli, remote.get("docker_err"), runUser)));
            String compose = remote.getOrDefault("compose", "").trim();
            boolean composeOk = !compose.isEmpty() && !"missing".equals(compose);
            items.add(preflightItem("compose", null, "Docker Compose", composeOk, composeOk ? "Version " + compose
                    : composeDownMessage(remote.get("compose_err"), dockerCli)));
        }

        // Probe sessions for dedicated build machines: one unreachable machine only fails its own probe items,
        // never interrupting the whole preflight
        ProbeContext probeCtx = new ProbeContext(mainHost, execOk, new LinkedHashMap<>(),
                new LinkedHashMap<>(), new LinkedHashMap<>());
        probeCtx.locations().put(mainHost, local ? PLATFORM_LOCATION : locationOf(server));
        // The main session ran POSIX commands successfully; its uname -s output is that machine's shell flavor
        // (key missing on failure, treated as unknown flavor)
        probeCtx.osByHost().put(mainHost, remote.getOrDefault(OS_KEY, ""));
        for (Map.Entry<String, List<WorkspaceProbe>> group : extraProbeGroups.entrySet()) {
            probeWorkspaceGroup(group.getKey(), group.getValue(), remote, probeCtx);
        }

        for (DeployService service : services) {
            // Build-machine workspaces are checked before deploy dirs: the continue branches below (no deploy
            // dir/invalid path/main session unavailable) do not affect the workspace-writability verdict, and
            // insufficient workspace permission is the top cause of build-step failures — it must not be swallowed
            List<WorkspaceProbe> serviceProbes = probes.stream()
                    .filter(probe -> probe.service().equals(service.getName()))
                    .toList();
            for (WorkspaceProbe probe : serviceProbes) {
                items.add(workspaceItem(probe, remote, probeCtx));
                Map<String, Object> artifactItem = artifactItem(probe, remote, probeCtx);
                if (artifactItem != null) {
                    items.add(artifactItem);
                }
            }
            Map<String, Object> sourceDirItem = sourceDirItem(service.getName(), serviceProbes);
            if (sourceDirItem != null) {
                items.add(sourceDirItem);
            }
            String dir = service.getDeployDir();
            if (dir == null || dir.isBlank()) {
                continue;
            }
            if (!isSafeDir(dir)) {
                items.add(preflightItem("dir", service.getName(), "Deploy dir", false,
                        "Invalid path: " + dir));
                continue;
            }
            if (!execOk) {
                items.add(preflightItem("dir", service.getName(), "Deploy dir", false,
                        local ? "Local execution unavailable, not checked" : "SSH unavailable, not checked"));
                items.add(preflightItem("disk", service.getName(), "Disk space", false,
                        local ? "Local execution unavailable, not checked" : "SSH unavailable, not checked"));
                continue;
            }
            String dirVerdict = remote.get("wdir:" + service.getName());
            boolean dirExists = "ok".equals(remote.get("dir:" + service.getName()));
            if (dirVerdict == null && PreflightProbe.classify(dir, osOf(probeCtx, mainHost))
                    == PreflightProbe.PathShape.WINDOWS_ON_POSIX) {
                // The target server already passed preflight with POSIX commands, so a drive-letter path cannot
                // be created on this machine at all
                items.add(preflightItem("dir", service.getName(), "Deploy dir", false,
                        "Path format mismatch: " + dir + ", the target server's shell is " + osOf(probeCtx, mainHost)
                                + "; Windows drive-letter paths cannot be created there; use an absolute path starting with /"));
            } else if (PreflightProbe.DENIED.equals(dirVerdict)) {
                // Whether the dir exists is secondary now: the run user cannot even create it, so deploy will
                // fail regardless
                items.add(preflightItem("dir", service.getName(), "Deploy dir", false,
                        "No write permission: " + dir + ", neither this directory nor any parent is writable; "
                                + "switch to a path writable by the run user, or have an admin create it and grant access beforehand"));
            } else if (dirExists) {
                items.add(preflightItem("dir", service.getName(), "Deploy dir", true,
                        PreflightProbe.WRITABLE.equals(dirVerdict) ? dir + " (writable)" : dir));
            } else if (hasDeployFilesStep(service)) {
                // Standard pipeline: the deploy_files step mkdir -p's the parent dir when writing files, so a
                // missing deploy dir is not a failure
                items.add(preflightItem("dir", service.getName(), "Deploy dir", true,
                        "Missing: " + dir + " (created automatically when deploy files are delivered at deploy time)"));
            } else {
                items.add(preflightItem("dir", service.getName(), "Deploy dir", false,
                        "Missing: " + dir
                                + (PreflightProbe.CREATABLE.equals(dirVerdict) ? " (parent writable, the run user may create it)" : "")
                                + ", and the pipeline has no deploy_files step; create the directory and place docker-compose.yml and .env first"));
            }
            long freeKb = parseLong(remote.get("disk:" + service.getName()), -1);
            boolean diskOk = freeKb >= DISK_MIN_FREE_KB;
            String diskMsg;
            if (freeKb < 0) {
                diskMsg = "Cannot determine free disk space (df unavailable or the deploy dir's mount is invisible)";
            } else if (!diskOk) {
                diskMsg = (freeKb / 1024 / 1024) + " GB free, below the 1 GB minimum";
            } else {
                diskMsg = (freeKb / 1024 / 1024) + " GB free";
            }
            items.add(preflightItem("disk", service.getName(), "Disk space", diskOk, diskMsg));
        }
        return preflightResult(items);
    }

    /**
     * Output summary appended when the preflight command fails (stderr already merged via redirectErrorStream):
     * bash syntax errors/missing commands become directly visible instead of a bare exit code nobody can debug
     */
    private String failureOutput(String output) {
        if (output == null || output.isBlank()) {
            return "";
        }
        String[] lines = output.trim().split("\n");
        StringBuilder summary = new StringBuilder(", output: ");
        for (int i = 0; i < Math.min(3, lines.length); i++) {
            String line = lines[i].trim();
            if (line.length() > 120) {
                line = line.substring(0, 120) + "...";
            }
            if (i > 0) {
                summary.append(" / ");
            }
            summary.append(line);
        }
        return summary.toString();
    }

    /**
     * Whether the service pipeline contains a deploy_files step: that step mkdir -p's parent directories when
     * writing files, so a missing deploy dir is auto-created on first deploy; a failed pipeline parse counts as
     * no such step (conservatively report failure, never silently pass)
     */
    private boolean hasDeployFilesStep(DeployService service) {
        String json = service.getPipelineSteps();
        if (json == null || json.isBlank()) {
            return false;
        }
        try {
            List<PipelineStepDef> defs = objectMapper.readValue(json,
                    new TypeReference<List<PipelineStepDef>>() { });
            return defs.stream().anyMatch(def -> "deploy_files".equals(def.getType()));
        } catch (Exception e) {
            log.warn("Failed to parse the service pipeline steps; deploy-dir preflight treats it as having no deploy_files step: {}",
                    service.getName(), e);
            return false;
        }
    }

    /**
     * Collects the write directories of build-type steps across service pipelines as build-machine workspace
     * probe items
     * <p>
     * Only values with {@code ${}} placeholders are skipped (preflight has no task context to resolve them):
     * unprobeable path shapes (Windows drive letters, relative paths) still get an item with a shape verdict from
     * {@link #workspaceItem} — silently skipping would make users believe "the config is fine", while these
     * shapes are guaranteed to fail in build steps
     */
    private List<WorkspaceProbe> collectWorkspaceProbes(List<DeployService> services) {
        List<WorkspaceProbe> probes = new ArrayList<>();
        for (DeployService service : services) {
            String json = service.getPipelineSteps();
            if (json == null || json.isBlank() || !isSafeToken(service.getName())) {
                continue;
            }
            List<PipelineStepDef> defs;
            try {
                defs = objectMapper.readValue(json, new TypeReference<List<PipelineStepDef>>() { });
            } catch (Exception e) {
                log.warn("Failed to parse the service pipeline steps; skipping build-machine workspace preflight: {}",
                        service.getName(), e);
                continue;
            }
            // A directory referenced by multiple steps is probed once, but the referencing step types (workspace/
            // build context) are remembered
            Map<String, Set<String>> dirs = new LinkedHashMap<>();
            for (PipelineStepDef def : defs) {
                String field = BUILD_DIR_FIELDS.get(def.getType());
                if (field == null || def.getConfig() == null
                        || !(def.getConfig().get(field) instanceof String raw)) {
                    continue;
                }
                String dir = raw.trim();
                if (!dir.isEmpty() && !dir.contains("${")) {
                    dirs.computeIfAbsent(dir, k -> new LinkedHashSet<>()).add(def.getType());
                }
            }
            Long buildServerId = service.getBuildServerId();
            String hostKey = buildServerId == null || serverManager.isLocal(buildServerId)
                    ? PLATFORM_HOST : SERVER_HOST_PREFIX + buildServerId;
            int index = 0;
            for (Map.Entry<String, Set<String>> entry : dirs.entrySet()) {
                probes.add(new WorkspaceProbe(service.getName(), entry.getKey(), hostKey,
                        "ws:" + service.getName() + ":" + index, entry.getValue()));
                index++;
            }
        }
        return probes;
    }

    /**
     * Collects workspace probe results on executors outside the main session: platform host runs locally, other
     * build machines each get one SSH session. Verdicts go into {@code verdicts}, execution location/shell flavor
     * into {@code ctx}, failure reasons also into {@code ctx} (no exceptions thrown; other probe items unaffected)
     */
    private void probeWorkspaceGroup(String hostKey, List<WorkspaceProbe> group, Map<String, String> verdicts,
                                     ProbeContext ctx) {
        // Probe the shell flavor before directories: even a machine with no probeable path can still answer
        // "whether a drive-letter path is valid on this machine"
        StringBuilder command = new StringBuilder(OS_PROBE_CLAUSE);
        for (WorkspaceProbe probe : group) {
            String clause = PreflightProbe.writabilityCheck(probe.key(), probe.dir());
            if (clause != null) {
                command.append("; ").append(clause);
            }
            String artifact = PreflightProbe.staleArtifactCheck(probe.artifactKey(), probe.dir());
            if (artifact != null) {
                command.append("; ").append(artifact);
            }
        }
        StringBuilder output = new StringBuilder();
        try {
            if (PLATFORM_HOST.equals(hostKey)) {
                ctx.locations().put(hostKey, PLATFORM_LOCATION);
                if (LocalShell.isCmdMode()) {
                    // On Windows without Git Bash the host can only run cmd, so POSIX probe commands cannot run:
                    // skip probing instead of falsely reporting failure
                    return;
                }
                int exit = new LocalCommandRunner().run(command.toString(),
                        line -> output.append(line).append('\n'));
                if (exit != 0) {
                    ctx.errors().put(hostKey, "Platform host execution failed (exit code " + exit + ")"
                            + failureOutput(output.toString()));
                    return;
                }
            } else {
                Long buildServerId = Long.valueOf(hostKey.substring(SERVER_HOST_PREFIX.length()));
                DeployServerManager.ServerWithCredential buildSw =
                        serverManager.loadWithCredential(buildServerId);
                DeployServer buildServer = buildSw == null ? null : buildSw.server();
                if (buildServer == null) {
                    ctx.errors().put(hostKey, "Build machine not found: " + buildServerId);
                    return;
                }
                if (buildServer.getStatus() == null || buildServer.getStatus() != 1) {
                    ctx.errors().put(hostKey, "Build machine is disabled: " + buildServer.getName());
                    return;
                }
                ctx.locations().put(hostKey, locationOf(buildServer));
                int exit = execOnTarget(buildServerId, buildServer, command.toString(),
                        line -> output.append(line).append('\n'));
                if (exit != 0) {
                    ctx.errors().put(hostKey, "Build machine connection failed (exit code " + exit + ")"
                            + failureOutput(output.toString()));
                    return;
                }
            }
            parseKeyValue(output.toString(), verdicts);
            ctx.osByHost().put(hostKey, verdicts.getOrDefault(OS_KEY, ""));
        } catch (Exception e) {
            ctx.errors().put(hostKey, "Build machine probe failed: " + e.getMessage());
        }
    }

    /**
     * Build-machine workspace/build-context preflight items: give the path-shape verdict first (POSIX cannot
     * judge these paths), then the three-state writability; when denied, both exits (change the path or change
     * the permission) are written directly for the user
     */
    private Map<String, Object> workspaceItem(WorkspaceProbe probe, Map<String, String> verdicts,
                                              ProbeContext ctx) {
        boolean context = probe.contextOnly();
        String key = context ? "context" : "workspace";
        String label = context ? "Build context" : "Build workspace";
        boolean merged = probe.hostKey().equals(ctx.mainHost());
        // No location annotation for probes on the same machine as the preflight main session (the dialog title
        // already names the server); only dedicated build machines get one
        String location = ctx.locations().getOrDefault(probe.hostKey(), "");
        String suffix = (merged || location.isEmpty()) ? "" : " (" + location + ")";

        if (!PreflightProbe.isProbeable(probe.dir())) {
            return pathShapeItem(probe, key, label, suffix, ctx);
        }
        if (merged && !ctx.execOk()) {
            return preflightItem(key, probe.service(), label, false,
                    "Preflight main session unavailable, not probed: " + probe.dir());
        }
        String error = ctx.errors().get(probe.hostKey());
        if (error != null) {
            return preflightItem(key, probe.service(), label, false, error + ", not probed: " + probe.dir());
        }
        String verdict = verdicts.get(probe.key());
        if (PreflightProbe.WRITABLE.equals(verdict)) {
            return preflightItem(key, probe.service(), label, true, probe.dir() + " writable" + suffix);
        }
        if (PreflightProbe.CREATABLE.equals(verdict)) {
            return preflightItem(key, probe.service(), label, true,
                    "Missing: " + probe.dir() + " (parent directory writable, auto-created at build time)" + suffix);
        }
        if (PreflightProbe.DENIED.equals(verdict)) {
            return preflightItem(key, probe.service(), label, false,
                    "No write permission: " + probe.dir() + suffix + ", neither this directory nor any parent is "
                            + "writable, so it cannot be auto-created at build time; switch to a path writable by the "
                            + "run user (e.g. its home directory or an authorized /data subdirectory), or have the "
                            + "directory created and granted to the run user on that machine beforehand");
        }
        return preflightItem(key, probe.service(), label, true, "Not probed: " + probe.dir() + suffix);
    }

    /**
     * Path-shape verdicts: paths POSIX probe commands cannot judge (Windows drive letters, relative paths,
     * illegal characters) must not be reported as a bare "not probed" — otherwise a drive-letter path configured
     * on a Linux build machine, a guaranteed failure, would slip through with a green dot
     */
    private Map<String, Object> pathShapeItem(WorkspaceProbe probe, String key, String label,
                                              String suffix, ProbeContext ctx) {
        String dir = probe.dir();
        String os = osOf(ctx, probe.hostKey());
        return switch (PreflightProbe.classify(dir, os)) {
            case WINDOWS_ON_POSIX -> preflightItem(key, probe.service(), label, false,
                    "Path format mismatch: " + dir + suffix + ", this machine's shell is " + os
                            + "; Windows drive-letter paths cannot be created on it; use an absolute path starting with /");
            case WINDOWS_UNCHECKED -> preflightItem(key, probe.service(), label, true,
                    "Not probed: " + dir + suffix + " is a Windows path; POSIX commands cannot judge its writability");
            default -> preflightItem(key, probe.service(), label, false,
                    "Invalid path: " + dir + suffix + ", must be absolute (POSIX starting with /, or a Windows drive-letter path)");
        };
    }

    /** Executor shell flavor (uname -s output); empty string when unknown */
    private static String osOf(ProbeContext ctx, String hostKey) {
        return ctx.osByHost().getOrDefault(hostKey, "");
    }

    /**
     * Stale build artifact preflight item: the workspace itself is writable, but its {@code target} cannot be
     * deleted by this build's run user — the build step's clean only reports an opaque {@code Failed to delete}
     * <p>
     * An item appears only when a real problem is found: clean artifacts (probed value empty) and never-probed
     * (key missing; the workspace item already gave the shape/session verdict) take no row in the preflight list
     *
     * @return the preflight item, or null when no hint is needed
     */
    private Map<String, Object> artifactItem(WorkspaceProbe probe, Map<String, String> verdicts, ProbeContext ctx) {
        String path = verdicts.get(probe.artifactKey());
        if (path == null || path.isBlank()) {
            return null;
        }
        boolean merged = probe.hostKey().equals(ctx.mainHost());
        String location = merged ? "" : ctx.locations().getOrDefault(probe.hostKey(), "");
        return preflightItem("artifacts", probe.service(), "Stale build artifacts", false,
                staleArtifactMessage(path, location));
    }

    /**
     * Stale-artifact hint text: the exact directory (with the execution location when on a non-main-session build
     * machine, otherwise users would clean the wrong machine) + cause + one directly executable cleanup command
     *
     * @param location execution location description (e.g. "Build machine xxx (ubuntu@10.0.0.1:22)"); empty
     *                 string for the main session or unknown
     */
    static String staleArtifactMessage(String path, String location) {
        String where = location == null || location.isBlank() ? "" : " (" + location + ")";
        return "Undeletable stale build artifacts: " + path + where + " — not writable by the build run user, so "
                + "clean cannot remove it. The most common cause is one workspace shared by multiple services where "
                + "someone built in container mode (the container writes target as root), or ran sudo mvn on the "
                + "machine. First clean the artifact directory as root on that machine (e.g. sudo rm -rf '" + path + "'), "
                + "then unify all services sharing that workspace onto the same build mode "
                + "(the build mode is configured in the service's source-build step; host toolchain build is recommended)";
    }

    /**
     * Preflight item for build-dir vs checkout-dir consistency: a build step's workspace must be the
     * workspace of some source-checkout step, otherwise at build time that directory holds no source
     * code at all and the build only yields cryptic errors such as Maven's "Could not find the selected
     * project in the reactor" (or npm ENOENT)
     * <p>
     * Emits an entry only on real inconsistency (a consistent setup takes no preflight row); if either
     * side carries {@code ${}} placeholders it cannot join the probe set and never misreports
     *
     * @return the preflight item, or null when no hint is needed
     */
    private Map<String, Object> sourceDirItem(String service, List<WorkspaceProbe> serviceProbes) {
        Set<String> checkoutDirs = new LinkedHashSet<>();
        List<String> buildDirs = new ArrayList<>();
        for (WorkspaceProbe probe : serviceProbes) {
            if (probe.stepTypes().contains("git_checkout")) {
                checkoutDirs.add(probe.dir());
            }
            if (probe.stepTypes().contains("docker_run")) {
                buildDirs.add(probe.dir());
            }
        }
        String mismatch = sourceDirMismatch(checkoutDirs, buildDirs);
        return mismatch == null ? null
                : preflightItem("sourceDir", service, "Source dir", false, mismatch);
    }

    /**
     * Directory comparison verdict: returns a directly displayable mismatch hint (both sides normalized), or null
     * when no hint is needed (no checkout step, no build step, or all matched)
     */
    static String sourceDirMismatch(Set<String> checkoutDirs, List<String> buildDirs) {
        if (checkoutDirs.isEmpty() || buildDirs.isEmpty()) {
            return null;
        }
        Set<String> checkouts = checkoutDirs.stream().map(DeployTaskManager::normalizeDir)
                .collect(Collectors.toCollection(LinkedHashSet::new));
        List<String> builds = buildDirs.stream().map(DeployTaskManager::normalizeDir)
                .filter(dir -> !checkouts.contains(dir)).distinct().toList();
        if (builds.isEmpty()) {
            return null;
        }
        return "Build dir(s) " + String.join(", ", builds) + " is not the workspace of any source-checkout step ("
                + String.join(", ", checkouts) + "); at build time that directory holds no source code; "
                + "configure both sides to use the same workspace directory";
    }

    /** Normalization for directory comparison: strips trailing separators ({@code /ws/} and {@code /ws} are the same directory) */
    static String normalizeDir(String dir) {
        String normalized = dir.trim().replaceAll("[/\\\\]+$", "");
        return normalized.isEmpty() ? dir.trim() : normalized;
    }

    /** Execution-location description for preflight display (same semantics as {@code StepContext#buildLocation}) */
    private static String locationOf(DeployServer host) {
        return "Build machine " + host.getName() + " (" + host.getSshUser() + "@" + host.getHost()
                + ":" + host.getSshPort() + ")";
    }

    /** Parses {@code key=value} lines from preflight output (non-kv lines like disk blocks naturally skip) */
    private void parseKeyValue(String output, Map<String, String> target) {
        for (String line : output.split("\n")) {
            int idx = line.indexOf('=');
            if (idx > 0) {
                target.put(line.substring(0, idx).trim(), line.substring(idx + 1).trim());
            }
        }
    }

    /**
     * Builds the preflight command: docker/compose/dir output single-line key=value data; disk items output raw
     * df -Pk text wrapped in disk:&lt;service-name&gt;:start/end markers, parsed locally by
     * {@link #parseDiskFreeKb}. df degrades in order: the deploy dir itself → its parent (may not exist on first
     * deploy) → the root filesystem (fallback). Note: the command must contain no double quotes — when Git Bash
     * (MSYS bash.exe) receives args via Java ProcessBuilder, $(...) inside double quotes is mis-parsed and
     * reports unexpected EOF (reproduced locally), so echo runs unquoted (all values are single tokens) and
     * dirname uses backticks; single quotes are unaffected
     */
    private String buildPreflightCommand(List<DeployService> services, List<WorkspaceProbe> mergedProbes) {
        StringBuilder cmd = new StringBuilder();
        // Collect the executor's shell flavor first: a Windows drive-letter path on a Linux machine cannot be
        // judged from the path alone
        cmd.append(OS_PROBE_CLAUSE);
        cmd.append("; ").append(DOCKER_PROBE_CLAUSE);
        cmd.append("; ").append(COMPOSE_PROBE_CLAUSE);
        for (DeployService service : services) {
            String dir = service.getDeployDir();
            String name = service.getName();
            if (dir == null || dir.isBlank() || !isSafeDir(dir) || !isSafeToken(name)) {
                continue;
            }
            cmd.append("; echo dir:").append(name)
                    .append("=$(test -d '").append(dir).append("' && echo ok || echo missing)");
            // Writability gets its own key: unprobeable paths such as Windows drive letters lack it, keeping the
            // original "existence-only" behavior
            String writable = PreflightProbe.writabilityCheck("wdir:" + name, dir);
            if (writable != null) {
                cmd.append("; ").append(writable);
            }
            cmd.append("; echo disk:").append(name).append(":start")
                    .append("; df -Pk '").append(dir)
                    .append("' 2>/dev/null || df -Pk `dirname '").append(dir)
                    .append("'` 2>/dev/null || df -Pk / 2>/dev/null")
                    .append("; echo disk:").append(name).append(":end");
        }
        for (WorkspaceProbe probe : mergedProbes) {
            String writable = PreflightProbe.writabilityCheck(probe.key(), probe.dir());
            if (writable != null) {
                cmd.append("; ").append(writable);
            }
            String artifact = PreflightProbe.staleArtifactCheck(probe.artifactKey(), probe.dir());
            if (artifact != null) {
                cmd.append("; ").append(artifact);
            }
        }
        return cmd.toString();
    }

    /**
     * Docker item wording for "the engine did not answer", told apart from the clues {@link #DOCKER_PROBE_CLAUSE}
     * collects. The fixes genuinely differ — socket permission, a stopped daemon, rootless Docker and a missing
     * CLI — while the old single "Not installed or daemon unavailable" line sent users to install Docker again on
     * a machine that already had it
     *
     * @param cliState  {@code docker_cli} value: ok / missing (blank = the key never arrived, treated as unknown)
     * @param errLine   first stderr line of {@code docker info}; null/blank when nothing was captured
     * @param runUser   SSH user the platform connects with, null for the platform host
     */
    static String dockerDownMessage(String cliState, String errLine, String runUser) {
        String err = errLine == null ? "" : errLine.trim();
        boolean named = runUser != null && !runUser.isBlank();
        String who = named ? "SSH user " + runUser : "the run user";
        if ("missing".equals(cliState)) {
            return "Docker CLI not found for " + who
                    + " (not installed, or the non-interactive SSH shell's PATH excludes it)";
        }
        if (err.isEmpty()) {
            return "Docker CLI works but the daemon did not answer (docker info produced no error text)";
        }
        String lower = err.toLowerCase();
        if (lower.contains("permission denied")) {
            // The usual cause when the CLI runs and only the engine is out of reach: /var/run/docker.sock
            // belongs to root:docker, and group changes need a new session (preflight opens one per run)
            return "Docker daemon unreachable: " + who + " cannot open /var/run/docker.sock (it belongs to root:docker); "
                    + "run sudo usermod -aG docker " + (named ? runUser : "<ssh user>")
                    + " and re-run the check - preflight opens a fresh SSH session every time, so the platform needs no restart";
        }
        if (lower.contains("cannot connect") || lower.contains("is the docker daemon running")) {
            return "Docker daemon is not running or listens elsewhere: " + err
                    + "; start it with systemctl start docker, and for rootless Docker the non-interactive SSH"
                    + " channel needs DOCKER_HOST in ~/.ssh/environment (bashrc is skipped there)";
        }
        return "Docker daemon unreachable: " + err;
    }

    /**
     * Docker Compose item wording for the missing case: an absent plugin and an absent CLI used to print the
     * same line, and the real message was thrown away by {@code 2>/dev/null}
     *
     * @param errLine  first stderr line of {@code docker compose version}
     * @param cliState {@code docker_cli} value, so a missing CLI is not blamed on the plugin
     */
    static String composeDownMessage(String errLine, String cliState) {
        String err = errLine == null ? "" : errLine.trim();
        if ("missing".equals(cliState)) {
            return "Docker CLI not found, so the compose plugin cannot run either";
        }
        if (err.isEmpty()) {
            return "Docker Compose unavailable (docker compose produced no error text)";
        }
        String lower = err.toLowerCase();
        if (lower.contains("not a docker command") || lower.contains("unknown command")
                || lower.contains("not installed") || lower.contains("no such plugin")) {
            return "Docker Compose plugin not installed; install docker-compose-plugin"
                    + " (the legacy docker-compose v1 binary is not detected here)";
        }
        return "Docker Compose unavailable: " + err;
    }

    /**
     * Parses the preflight disk block: between the disk:&lt;service-name&gt;:start/end markers lies raw df -Pk
     * output; take the first valid data row (5th column Capacity ends with %) and return the column before it
     * (Available, KB). Multiple df outputs in the degradation chain land in the same block — the first success is
     * the target mount. Locating by the Capacity column instead of a fixed column order: Git Bash's df device
     * names may contain spaces (e.g. C:/Program Files/Git), which would misalign fixed columns. Parsing happens
     * locally; the remote needs no awk/sed text tools
     */
    private long parseDiskFreeKb(String output, String name) {
        String begin = "disk:" + name + ":start";
        String end = "disk:" + name + ":end";
        List<String> block = new ArrayList<>();
        boolean in = false;
        for (String line : output.split("\n")) {
            String trimmed = line.trim();
            if (trimmed.equals(begin)) {
                in = true;
                block.clear();
            } else if (in && trimmed.equals(end)) {
                break;
            } else if (in && !trimmed.isEmpty()) {
                block.add(trimmed);
            }
        }
        for (String line : block) {
            String[] fields = line.split("\\s+");
            for (int i = 4; i < fields.length; i++) {
                if (fields[i].endsWith("%")) {
                    return parseLong(fields[i - 1], -1);
                }
            }
        }
        return -1;
    }

    private Map<String, Object> preflightItem(String key, String scope, String label,
                                              boolean passed, String message) {
        Map<String, Object> item = new LinkedHashMap<>();
        item.put("key", key);
        item.put("scope", scope);
        item.put("label", label);
        item.put("passed", passed);
        item.put("message", message);
        return item;
    }

    private Map<String, Object> preflightResult(List<Map<String, Object>> items) {
        boolean passed = items.stream().allMatch(item -> Boolean.TRUE.equals(item.get("passed")));
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("passed", passed);
        result.put("items", items);
        return result;
    }

    private boolean isSafeDir(String dir) {
        try {
            CommandValidator.validateDeployDir(dir);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private boolean isSafeToken(String token) {
        try {
            CommandValidator.validateToken(token, "service identifier");
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private long parseLong(String value, long defaultValue) {
        if (value == null || value.isBlank()) {
            return defaultValue;
        }
        try {
            return Long.parseLong(value.trim());
        } catch (NumberFormatException e) {
            return defaultValue;
        }
    }

    /**
     * Service container status overview (runs docker compose ps on the given server)
     * <p>
     * Prefers --format json for a structured container list; falls back to raw text on older compose versions
     */
    public Map<String, Object> serviceStatus(Long serverId, Long serviceId) {
        DeployService service = serviceRepository.selectById(serviceId);
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + serviceId);
        }
        CommandValidator.validateDeployDir(service.getDeployDir());
        boolean local = serverManager.isLocal(serverId);
        DeployServer server = local ? serverManager.loadServer(serverId)
                : serverManager.loadWithCredential(serverId).server();
        if (server == null) {
            throw new IllegalArgumentException("Target server not found: " + serverId);
        }
        List<String> lines = new ArrayList<>();
        try {
            int exit = execOnTarget(serverId, server,
                    "cd " + LocalShell.quote(service.getDeployDir()) + " && (docker compose ps --format json "
                            + service.getName() + " || docker compose ps " + service.getName() + " || true)",
                    lines::add);
            if (exit != 0 && lines.isEmpty()) {
                throw new IllegalStateException("Failed to get container status (exit code " + exit + ")");
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to get container status: " + e.getMessage(), e);
        }
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("output", String.join("\n", lines));
        result.put("containers", parseComposePs(lines));
        return result;
    }

    /**
     * Lists service IDs that have deployed successfully on the given server (filter for the service status page;
     * converted to strings to avoid snowflake ID precision loss)
     */
    public List<String> deployedServiceIds(Long serverId) {
        return taskRepository.findSuccessServiceIds(serverId).stream()
                .map(String::valueOf)
                .toList();
    }

    /**
     * Parses docker compose ps --format json output (one JSON object per line)
     */
    private List<Map<String, Object>> parseComposePs(List<String> lines) {
        List<Map<String, Object>> containers = new ArrayList<>();
        for (String line : lines) {
            String trimmed = line.trim();
            if (!trimmed.startsWith("{")) {
                continue;
            }
            try {
                Map<String, Object> raw = objectMapper.readValue(trimmed,
                        new TypeReference<Map<String, Object>>() { });
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("name", composeField(raw, "Name", "name"));
                item.put("service", composeField(raw, "Service", "service"));
                item.put("state", composeField(raw, "State", "state"));
                item.put("status", composeField(raw, "Status", "status"));
                item.put("health", composeField(raw, "Health", "health"));
                item.put("image", composeField(raw, "Image", "image"));
                item.put("ports", formatPublishers(raw.get("Publishers"), raw.get("publishers")));
                containers.add(item);
            } catch (Exception e) {
                log.debug("Failed to parse compose ps output: {}", trimmed);
            }
        }
        return containers;
    }

    /** Takes the first non-blank value among candidate field names (tolerates case differences across compose versions) */
    private String composeField(Map<String, Object> raw, String... keys) {
        for (String key : keys) {
            Object value = raw.get(key);
            if (value != null && !String.valueOf(value).isBlank()) {
                return String.valueOf(value);
            }
        }
        return null;
    }

    /** Formats published ports: 0.0.0.0:8080->8080/tcp (multiple entries comma-separated) */
    private String formatPublishers(Object publishers, Object lowerCasePublishers) {
        Object value = publishers == null ? lowerCasePublishers : publishers;
        if (!(value instanceof List<?> list) || list.isEmpty()) {
            return null;
        }
        List<String> ports = new ArrayList<>();
        for (Object element : list) {
            if (!(element instanceof Map<?, ?> publisher)) {
                continue;
            }
            Object published = publisher.get("PublishedPort");
            Object target = publisher.get("TargetPort");
            if (published == null || target == null) {
                continue;
            }
            Object url = publisher.get("URL");
            Object protocol = publisher.get("Protocol");
            String host = url == null || String.valueOf(url).isBlank() ? "0.0.0.0" : String.valueOf(url);
            ports.add(host + ":" + published + "->" + target + "/"
                    + (protocol == null ? "tcp" : protocol));
        }
        return ports.isEmpty() ? null : String.join(", ", ports);
    }

    private DeployServerManager.ServerWithCredential requireEnabledServer(Long serverId) {
        // Target is the platform host: load without credentials, only validate the enabled status
        if (serverManager.isLocal(serverId)) {
            DeployServer local = serverManager.loadServer(serverId);
            if (local.getStatus() == null || local.getStatus() != 1) {
                throw new IllegalArgumentException("Target server is disabled");
            }
            return new DeployServerManager.ServerWithCredential(local, null);
        }
        DeployServerManager.ServerWithCredential sw = serverManager.loadWithCredential(serverId);
        if (sw == null) {
            throw new IllegalArgumentException("Target server not found: " + serverId);
        }
        if (sw.server().getStatus() == null || sw.server().getStatus() != 1) {
            throw new IllegalArgumentException("Target server is disabled");
        }
        return sw;
    }

    /**
     * Deploy-target validation: beyond "exists and enabled", the server's purpose must allow being a deploy
     * target (target/both). The deploy-target dropdown in the UI already filters by purpose, but Webhooks/scheduled
     * tasks/API calls bypass the UI — deploying a service onto a "build-only" machine means running a deploy on a
     * machine with no directory or compose conventions, with obscure failure points; hence rejected at the entry
     */
    private DeployServerManager.ServerWithCredential requireTargetServer(Long serverId) {
        DeployServerManager.ServerWithCredential sw = requireEnabledServer(serverId);
        if (!serverManager.isTargetable(serverId)) {
            throw new IllegalArgumentException("Target server [" + sw.server().getName()
                    + "] is not usable as a deploy target (currently build-only); go to Server Management and change its purpose to Deploy target or Both");
        }
        return sw;
    }

    private String operator() {
        String account = UserContext.getAccount();
        return account == null || account.isBlank() ? "system" : account;
    }

    /**
     * Runs one command on the target server: the built-in platform-host record runs locally without SSH, remote
     * servers go over SSH (same semantics as {@link SshExecutor#executeOnce}, returns the exit code)
     */
    private int execOnTarget(Long serverId, DeployServer server, String command,
                             SshExecutor.LineListener listener) throws Exception {
        if (serverManager.isLocal(serverId)) {
            return new LocalCommandRunner().run(command, listener);
        }
        return sshExecutor.executeOnce(server, serverManager.loadWithCredential(serverId).plainCredential(),
                command, listener);
    }

    private DeployTask mustGet(Long id) {
        DeployTask task = taskRepository.selectById(id);
        if (task == null) {
            throw new IllegalArgumentException("Task not found: " + id);
        }
        return task;
    }

    /**
     * Millis-epoch to local time; conditional-wrapper arguments are eagerly evaluated, so this method is called
     * even when beginTime/endTime is null — must tolerate null
     */
    private LocalDateTime toTime(Long epochMillis) {
        return epochMillis == null ? null
                : Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

    private TaskResp toResp(DeployTask task) {
        return toResp(task, false);
    }

    /**
     * @param withSteps whether to fill step statuses (detail/create do, page does not to save queries)
     */
    private TaskResp toResp(DeployTask task, boolean withSteps) {
        TaskResp resp = TaskResp.builder()
                .id(task.getId())
                .serverId(task.getServerId())
                .serverName(task.getServerName())
                .serviceId(task.getServiceId())
                .serviceName(task.getServiceName())
                .envId(task.getEnvId())
                .action(task.getAction())
                .deployTag(task.getDeployTag())
                .profile(task.getProfile())
                .jvmOpts(task.getJvmOpts())
                .triggerType(task.getTriggerType())
                .triggerBy(task.getTriggerBy())
                .status(task.getStatus())
                .errorMsg(task.getErrorMsg())
                .startTime(format(task.getStartTime()))
                .endTime(format(task.getEndTime()))
                .costMs(task.getCostMs())
                .createdAt(format(task.getCreatedAt()))
                .build();
        if (withSteps) {
            resp.setSteps(taskStepRepository.findByTaskId(task.getId()).stream()
                    .map(PipelineFlow::toResp)
                    .toList());
        }
        return resp;
    }

    private TaskLogResp toLogResp(DeployTaskLog logLine) {
        return TaskLogResp.builder()
                .taskId(logLine.getTaskId())
                .lineNo(logLine.getLineNo())
                .content(logLine.getContent())
                .stepNo(logLine.getStepNo())
                .logTime(format(logLine.getLogTime()))
                .build();
    }

    private String format(LocalDateTime time) {
        return time == null ? null : time.format(FMT);
    }
}
