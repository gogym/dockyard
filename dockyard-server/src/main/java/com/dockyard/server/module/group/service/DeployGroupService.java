package com.dockyard.server.module.group.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.module.deploy.event.TaskTerminalEvent;
import com.dockyard.server.module.deploy.repository.DeployTaskRepository;
import com.dockyard.server.module.deploy.service.DeployTaskManager;
import com.dockyard.server.module.group.repository.DeployGroupRepository;
import com.dockyard.server.module.group.repository.DeployGroupRunRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.domain.entity.DeployGroup;
import com.dockyard.server.domain.entity.DeployGroupRun;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.GroupRunQueryReq;
import com.dockyard.server.domain.dto.req.GroupSaveReq;
import com.dockyard.server.domain.dto.resp.GroupResp;
import com.dockyard.server.domain.dto.resp.GroupRunResp;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import com.dockyard.server.common.TaskStatus;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;

/**
 * Service orchestration group: services inside a group publish serially in order, and the next deploy task
 * starts automatically once the previous task reaches a terminal state
 * <p>
 * Execution reuses {@link DeployTaskManager#createAutoTask} (triggerType=group); the run-record state machine
 * (currentIndex) is advanced in real time by task terminal events ({@link TaskTerminalEvent}), and the
 * low-frequency fallback poll only picks up orphaned records after service restarts and missed events.
 * In-progress publishes keep advancing after a platform restart.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeployGroupService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final ObjectMapper objectMapper = new ObjectMapper();

    private final DeployGroupRepository groupRepository;
    private final DeployGroupRunRepository runRepository;
    private final DeployServiceRepository serviceRepository;
    private final DeployServerRepository serverRepository;
    private final DeployTaskManager taskManager;
    private final DeployTaskRepository taskRepository;
    private final AuditService auditService;

    /**
     * Fallback poll interval: normal advancement is driven immediately by deploy task terminal events
     * ({@link TaskTerminalEvent}); the poll only covers orphaned run records after service restarts and
     * missed-event scenarios
     */
    private static final long ADVANCE_DELAY_SECONDS = 60;

    private ThreadPoolTaskScheduler scheduler;

    /** Run records currently advancing (runId-level mutex: the event callback and the fallback poll may fire concurrently for the same record) */
    private final Set<Long> advancingRuns = ConcurrentHashMap.newKeySet();

    @PostConstruct
    public void init() {
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("deploy-group-");
        scheduler.setDaemon(true);
        scheduler.initialize();
        scheduler.scheduleWithFixedDelay(this::advanceAll, Duration.ofSeconds(ADVANCE_DELAY_SECONDS));
        log.info("Orchestration-group scheduler started (fallback poll interval {}s, normal advancement driven by task terminal events)", ADVANCE_DELAY_SECONDS);
    }

    @PreDestroy
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    /**
     * A service item inside a publishing group (snapshot element: carries display redundancy so it stays
     * truthful after the service/server is deleted)
     */
    public record GroupItemSnapshot(Long serviceId, Long serverId, String tag,
                                    String serviceName, String serverName) {
    }

    // ==================== Group CRUD ====================

    /**
     * Group list (full set, newest first)
     */
    public List<GroupResp> list() {
        LambdaQueryWrapper<DeployGroup> wrapper = new LambdaQueryWrapper<>();
        wrapper.orderByDesc(DeployGroup::getId);
        return groupRepository.selectList(wrapper).stream().map(DeployGroupService::toResp).toList();
    }

    /**
     * Saves a group (create/edit): validates every item's service/server and falls back to the service default server
     */
    public GroupResp save(GroupSaveReq req) {
        String name = req.getName().trim();
        // Name uniqueness
        LambdaQueryWrapper<DeployGroup> dupWrapper = new LambdaQueryWrapper<>();
        dupWrapper.eq(DeployGroup::getName, name);
        if (req.getId() != null) {
            dupWrapper.ne(DeployGroup::getId, req.getId());
        }
        if (groupRepository.selectCount(dupWrapper) > 0) {
            throw new IllegalArgumentException("Group name already exists: " + name);
        }

        List<GroupItemSnapshot> snapshots = new ArrayList<>();
        for (GroupSaveReq.GroupItemReq item : req.getItems()) {
            if (item.getServiceId() == null) {
                throw new IllegalArgumentException("Group item is missing a service ID");
            }
            DeployService service = serviceRepository.selectById(item.getServiceId());
            if (service == null) {
                throw new IllegalArgumentException("Service not found: " + item.getServiceId());
            }
            if (service.getStatus() == null || service.getStatus() != 1) {
                throw new IllegalArgumentException("Service is disabled: " + service.getName());
            }
            Long serverId = item.getServerId() != null ? item.getServerId() : service.getDefaultServerId();
            if (serverId == null) {
                throw new IllegalArgumentException("Service [" + service.getName()
                        + "] has no deploy server specified and no default deploy server configured");
            }
            DeployServer server = serverRepository.selectById(serverId);
            if (server == null) {
                throw new IllegalArgumentException("Deploy server not found: " + serverId);
            }
            String tag = item.getTag() == null || item.getTag().isBlank() ? null : item.getTag().trim();
            // Same charset validation as single-service deploys: the tag gets embedded into docker commands, and
            // only storing it in the snapshot makes the failure explode at publish time where it is hardest to trace
            if (tag != null) {
                CommandValidator.checkedToken(tag, "image tag");
            }
            snapshots.add(new GroupItemSnapshot(service.getId(), serverId, tag,
                    service.getName(), server.getName()));
        }

        DeployGroup group = req.getId() == null ? new DeployGroup() : mustGet(req.getId());
        group.setName(name);
        group.setRemark(req.getRemark());
        group.setItems(toJson(snapshots));
        group.setFailPolicy(resolveFailPolicy(req.getFailPolicy()));
        group.setStatus(req.getId() == null ? 1 : group.getStatus());
        if (req.getId() == null) {
            group.setCreatedAt(LocalDateTime.now());
        }
        group.setUpdatedAt(LocalDateTime.now());
        if (req.getId() == null) {
            groupRepository.insert(group);
        } else {
            groupRepository.updateById(group);
        }
        auditService.record("group_save", "group", group.getId(), group.getName(),
                snapshots.size() + " services, order=" + snapshots.stream()
                        .map(GroupItemSnapshot::serviceName).toList());
        log.info("Saved group id={} name={} items={} operator={}",
                group.getId(), group.getName(), snapshots.size(), operator());
        return toResp(group);
    }

    /**
     * Deletes a group (groups with an in-progress publish cannot be deleted)
     */
    public void delete(Long id) {
        DeployGroup group = mustGet(id);
        if (hasRunningRun(id)) {
            throw new IllegalStateException("Group is publishing; cannot delete");
        }
        groupRepository.deleteById(id);
        auditService.record("group_delete", "group", group.getId(), group.getName(), "Deleted group");
        log.info("Deleted group id={} name={} operator={}", group.getId(), group.getName(), operator());
    }

    // ==================== One-click publish ====================

    /**
     * One-click publish: creates the run record and starts the first service's deploy task; the rest is
     * advanced by the fallback poll
     */
    public GroupRunResp publish(Long groupId) {
        DeployGroup group = mustGet(groupId);
        if (group.getStatus() == null || group.getStatus() != 1) {
            throw new IllegalStateException("Group is disabled");
        }
        if (hasRunningRun(groupId)) {
            // Boilerplate migration point 2/3: the front-end group/index.vue publish-conflict toast depends on
            // this error code (51101), no longer matching the old Chinese message text
            throw new JenkinsBizException(JenkinsErrorCode.DEPLOY_CONFLICT, "Group publish already in progress");
        }
        List<GroupItemSnapshot> items = parseItems(group.getItems());
        if (items.isEmpty()) {
            throw new IllegalStateException("Group is empty; edit its services first");
        }

        DeployGroupRun run = new DeployGroupRun();
        run.setGroupId(group.getId());
        run.setGroupName(group.getName());
        run.setStatus(TaskStatus.RUNNING);
        run.setCurrentIndex(0);
        run.setItemsSnapshot(toJson(items));
        run.setTaskIds("[]");
        run.setTriggerBy(operator());
        run.setStartTime(LocalDateTime.now());
        run.setCreatedAt(LocalDateTime.now());
        runRepository.insert(run);

        try {
            startItem(run, items.get(0));
        } catch (Exception e) {
            fail(run, "Failed to start the first service: " + e.getMessage());
            throw e;
        }
        auditService.record("group_publish", "group", group.getId(), group.getName(),
                "One-click publish, " + items.size() + " services in total");
        log.info("Group publish started runId={} group={} items={} operator={}",
                run.getId(), group.getName(), items.size(), operator());
        return toRunResp(run);
    }

    /**
     * Starts the deploy task for the service at the current index and appends the task ID to the run record
     */
    private void startItem(DeployGroupRun run, GroupItemSnapshot item) {
        DeployService service = serviceRepository.selectById(item.serviceId());
        if (service == null || service.getStatus() == null || service.getStatus() != 1) {
            throw new IllegalStateException("Service not found or disabled: " + item.serviceName());
        }
        DeployTask task = taskManager.createAutoTask(service, item.serverId(), item.serverName(),
                item.tag(), "group", operator());
        if (task == null) {
            throw new IllegalStateException("Service [" + item.serviceName() + "] already has a deploy task running");
        }
        List<Long> taskIds = parseTaskIds(run.getTaskIds());
        taskIds.add(task.getId());
        run.setTaskIds(toJson(taskIds));
        runRepository.updateById(run);
        log.info("Group started service deploy runId={} index={} service={} taskId={}",
                run.getId(), run.getCurrentIndex(), item.serviceName(), task.getId());
    }
    
    // ==================== Background advancement (event-driven + fallback poll) ====================

    /**
     * Fallback poll: advances all in-progress publishes (safety net for missed events).
     * Current task succeeded → start the next one; failed/canceled → terminate
     */
    void advanceAll() {
        try {
            LambdaQueryWrapper<DeployGroupRun> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(DeployGroupRun::getStatus, TaskStatus.RUNNING);
            for (DeployGroupRun run : runRepository.selectList(wrapper)) {
                advanceGuarded(run);
            }
        } catch (Exception e) {
            log.warn("Orchestration-group fallback poll advance failed", e);
        }
    }
    
    /**
     * Task terminal event callback: advances immediately, event-driven (replaces high-frequency polling).
     * Advances only when the event's task is exactly the current-index task of some in-progress run;
     * duplicate events are naturally idempotent (after advancing, currentIndex points to the next task and
     * no longer matches)
     */
    @EventListener
    public void onTaskTerminal(TaskTerminalEvent event) {
        try {
            LambdaQueryWrapper<DeployGroupRun> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(DeployGroupRun::getStatus, TaskStatus.RUNNING);
            for (DeployGroupRun run : runRepository.selectList(wrapper)) {
                List<Long> taskIds = parseTaskIds(run.getTaskIds());
                int index = run.getCurrentIndex() == null ? 0 : run.getCurrentIndex();
                if (index < taskIds.size() && event.taskId().equals(taskIds.get(index))) {
                    advanceGuarded(run);
                }
            }
        } catch (Exception e) {
            log.warn("Orchestration-group event-driven advance failed taskId={}", event.taskId(), e);
        }
    }
    
    /**
     * Advances a single run record (runId-level mutex; skips when already advancing — a later event or the
     * fallback poll covers it)
     */
    private void advanceGuarded(DeployGroupRun run) {
        if (!advancingRuns.add(run.getId())) {
            return;
        }
        try {
            advance(run);
        } catch (Exception e) {
            fail(run, e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage());
        } finally {
            advancingRuns.remove(run.getId());
        }
    }

    private void advance(DeployGroupRun run) {
        List<Long> taskIds = parseTaskIds(run.getTaskIds());
        int index = run.getCurrentIndex() == null ? 0 : run.getCurrentIndex();
        if (index >= taskIds.size()) {
            fail(run, "Inconsistent run state: current index out of range (index=" + index + ")");
            return;
        }
        DeployTask task = taskRepository.selectById(taskIds.get(index));
        if (task == null) {
            fail(run, "Deploy task not found: " + taskIds.get(index));
            return;
        }
        String status = task.getStatus();
        if (TaskStatus.SUCCESS.equals(status)) {
            List<GroupItemSnapshot> items = parseItems(run.getItemsSnapshot());
            int next = index + 1;
            if (next >= items.size()) {
                succeed(run);
                return;
            }
            run.setCurrentIndex(next);
            runRepository.updateById(run);
            startItem(run, items.get(next));
        } else if (TaskStatus.FAILED.equals(status) || TaskStatus.CANCELED.equals(status)
                || TaskStatus.INTERRUPTED.equals(status)) {
            // interrupted must be converged the same way as failed: instance crash / lease expiry produce this
            // terminal state via startup reconciliation or the watchdog; leaving it unconverged here would pin
            // the whole run record at "publishing" forever (no event or poll could push it forward)
            String reason = "Deploy task of service #" + (index + 1) + " [" + task.getServiceName()
                    + "] ended with status " + status + (task.getErrorMsg() == null ? "" : ": " + task.getErrorMsg());
            if (isContinuePolicy(run.getGroupId())) {
                // continue policy: record the failure, skip, keep going with the remaining services
                List<GroupItemSnapshot> items = parseItems(run.getItemsSnapshot());
                String note = reason + "; skipped, continuing with the remaining services";
                run.setErrorMsg(run.getErrorMsg() == null ? note : run.getErrorMsg() + "\n" + note);
                int next = index + 1;
                if (next >= items.size()) {
                    run.setErrorMsg((run.getErrorMsg() == null ? "" : run.getErrorMsg() + "\n")
                            + "Publish completed (some services failed, including skipped items)");
                    succeed(run);
                    return;
                }
                run.setCurrentIndex(next);
                runRepository.updateById(run);
                try {
                    startItem(run, items.get(next));
                } catch (Exception e) {
                    fail(run, "Failed to start the next service: " + e.getMessage());
                }
            } else {
                fail(run, reason);
            }
        }
        // pending/running/awaiting_approval: keep waiting for the next poll
    }

    /**
     * Resolves the failure policy: blank/invalid values fall back to abort
     */
    private String resolveFailPolicy(String failPolicy) {
        String value = failPolicy == null ? "" : failPolicy.trim().toLowerCase();
        if (value.isEmpty()) {
            return "abort";
        }
        if (!"abort".equals(value) && !"continue".equals(value)) {
            throw new IllegalArgumentException("Failure policy supports only abort/continue");
        }
        return value;
    }

    /**
     * Whether the group uses the continue failure policy (missing group/blank field counts as abort)
     */
    private boolean isContinuePolicy(Long groupId) {
        DeployGroup group = groupRepository.selectById(groupId);
        return group != null && "continue".equals(group.getFailPolicy());
    }

    /**
     * Reruns a single failed service: creates a fresh deploy task for the service at the given index of the
     * run record (not attached back to that run)
     */
    public Long rerunItem(Long runId, int index) {
        DeployGroupRun run = runRepository.selectById(runId);
        if (run == null) {
            throw new IllegalArgumentException("Run record not found: " + runId);
        }
        List<GroupItemSnapshot> items = parseItems(run.getItemsSnapshot());
        if (index < 0 || index >= items.size()) {
            throw new IllegalArgumentException("Service index out of range: " + index);
        }
        List<Long> taskIds = parseTaskIds(run.getTaskIds());
        Long prevTaskId = index < taskIds.size() ? taskIds.get(index) : null;
        DeployTask prevTask = prevTaskId == null ? null : taskRepository.selectById(prevTaskId);
        if (prevTask != null && !isRerunnable(prevTask.getStatus())) {
            throw new IllegalStateException("Only failed, canceled, or interrupted services can be rerun");
        }
        GroupItemSnapshot item = items.get(index);
        DeployService service = serviceRepository.selectById(item.serviceId());
        if (service == null || service.getStatus() == null || service.getStatus() != 1) {
            throw new IllegalStateException("Service not found or disabled: " + item.serviceName());
        }
        DeployTask task = taskManager.createAutoTask(service, item.serverId(), item.serverName(),
                item.tag(), "group", operator());
        if (task == null) {
            throw new IllegalStateException("Service [" + item.serviceName() + "] already has a deploy task running");
        }
        auditService.record("group_rerun", "group", run.getGroupId(), run.getGroupName(),
                "Reran service #" + (index + 1) + " [" + item.serviceName() + "], new task #" + task.getId());
        log.info("Group rerun service runId={} index={} service={} taskId={}",
                runId, index, item.serviceName(), task.getId());
        return task.getId();
    }

    /** Rerunnable terminal states: failed, canceled, interrupted (succeeded and still-running items must not be re-dispatched) */
    private boolean isRerunnable(String status) {
        return TaskStatus.FAILED.equals(status) || TaskStatus.CANCELED.equals(status)
                || TaskStatus.INTERRUPTED.equals(status);
    }

    private void succeed(DeployGroupRun run) {
        run.setStatus(TaskStatus.SUCCESS);
        run.setEndTime(LocalDateTime.now());
        runRepository.updateById(run);
        log.info("Group publish completed runId={} group={}", run.getId(), run.getGroupName());
    }

    private void fail(DeployGroupRun run, String reason) {
        run.setStatus(TaskStatus.FAILED);
        run.setErrorMsg(reason == null ? "Unknown reason" : reason);
        run.setEndTime(LocalDateTime.now());
        runRepository.updateById(run);
        log.warn("Group publish failed runId={} group={} reason={}", run.getId(), run.getGroupName(), reason);
    }

    // ==================== Run-record queries ====================

    /**
     * Run-record list (last 50, optional groupId/status filters)
     */
    public List<GroupRunResp> listRuns(GroupRunQueryReq req) {
        LambdaQueryWrapper<DeployGroupRun> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(req != null && req.getGroupId() != null, DeployGroupRun::getGroupId, req == null ? null : req.getGroupId())
               .eq(req != null && req.getStatus() != null && !req.getStatus().isBlank(),
                       DeployGroupRun::getStatus, req == null ? null : req.getStatus())
               .orderByDesc(DeployGroupRun::getId)
               .last("LIMIT 50");
        return runRepository.selectList(wrapper).stream().map(this::toRunResp).toList();
    }

    private GroupRunResp toRunResp(DeployGroupRun run) {
        List<GroupItemSnapshot> items = parseItems(run.getItemsSnapshot());
        List<Long> taskIds = parseTaskIds(run.getTaskIds());
        List<GroupRunResp.GroupRunItem> runItems = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) {
            GroupItemSnapshot item = items.get(i);
            Long taskId = i < taskIds.size() ? taskIds.get(i) : null;
            DeployTask task = taskId == null ? null : taskRepository.selectById(taskId);
            runItems.add(GroupRunResp.GroupRunItem.builder()
                    .serviceName(item.serviceName())
                    .serverName(item.serverName())
                    .tag(item.tag())
                    .taskId(taskId)
                    .taskStatus(task == null ? (i == run.getCurrentIndex() ? TaskStatus.RUNNING : null) : task.getStatus())
                    .taskError(task == null ? null : task.getErrorMsg())
                    .build());
        }
        return GroupRunResp.builder()
                .id(run.getId())
                .groupId(run.getGroupId())
                .groupName(run.getGroupName())
                .status(run.getStatus())
                .currentIndex(run.getCurrentIndex())
                .items(runItems)
                .triggerBy(run.getTriggerBy())
                .startTime(run.getStartTime() == null ? null : run.getStartTime().format(FMT))
                .endTime(run.getEndTime() == null ? null : run.getEndTime().format(FMT))
                .errorMsg(run.getErrorMsg())
                .build();
    }

    // ==================== Internal helpers ====================

    private boolean hasRunningRun(Long groupId) {
        LambdaQueryWrapper<DeployGroupRun> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployGroupRun::getGroupId, groupId).eq(DeployGroupRun::getStatus, TaskStatus.RUNNING);
        return runRepository.selectCount(wrapper) > 0;
    }

    private DeployGroup mustGet(Long id) {
        DeployGroup group = groupRepository.selectById(id);
        if (group == null) {
            throw new IllegalArgumentException("Group not found: " + id);
        }
        return group;
    }

    private List<GroupItemSnapshot> parseItems(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<GroupItemSnapshot>>() {});
        } catch (Exception e) {
            log.warn("Failed to parse group item snapshot", e);
            return new ArrayList<>();
        }
    }

    private List<Long> parseTaskIds(String json) {
        if (json == null || json.isBlank()) {
            return new ArrayList<>();
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<Long>>() {});
        } catch (Exception e) {
            log.warn("Failed to parse task ID list", e);
            return new ArrayList<>();
        }
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("JSON serialization failed", e);
        }
    }

    private static GroupResp toResp(DeployGroup group) {
        List<GroupItemSnapshot> snapshots = new ArrayList<>();
        try {
            if (group.getItems() != null && !group.getItems().isBlank()) {
                snapshots = new ObjectMapper().readValue(group.getItems(),
                        new TypeReference<List<GroupItemSnapshot>>() {});
            }
        } catch (Exception ignored) {
            // On parse failure return an empty group
        }
        List<GroupResp.GroupItem> items = snapshots.stream()
                .map(s -> GroupResp.GroupItem.builder()
                        .serviceId(s.serviceId())
                        .serverId(s.serverId())
                        .tag(s.tag())
                        .build())
                .toList();
        return GroupResp.builder()
                .id(group.getId())
                .name(group.getName())
                .remark(group.getRemark())
                .status(group.getStatus())
                .failPolicy(group.getFailPolicy() == null || group.getFailPolicy().isBlank()
                        ? "abort" : group.getFailPolicy())
                .items(items)
                .createdAt(group.getCreatedAt() == null ? null : group.getCreatedAt().format(FMT))
                .updatedAt(group.getUpdatedAt() == null ? null : group.getUpdatedAt().format(FMT))
                .build();
    }

    private String operator() {
        String account = UserContext.getAccount();
        return account == null || account.isBlank() ? "system" : account;
    }
}
