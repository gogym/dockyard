package com.dockyard.server.module.deploy.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.deploy.service.ContainerLogService;
import com.dockyard.server.module.deploy.service.DeployTaskManager;
import com.dockyard.server.domain.dto.req.ContainerLogReq;
import com.dockyard.server.domain.dto.req.DeployTaskCreateReq;
import com.dockyard.server.domain.dto.req.DiskCleanupReq;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.PreflightReq;
import com.dockyard.server.domain.dto.req.PromoteReq;
import com.dockyard.server.domain.dto.req.RejectReq;
import com.dockyard.server.domain.dto.req.RollbackReq;
import com.dockyard.server.domain.dto.req.ServerIdReq;
import com.dockyard.server.domain.dto.req.ServiceStatusReq;
import com.dockyard.server.domain.dto.req.TaskBatchReq;
import com.dockyard.server.domain.dto.req.TaskListReq;
import com.dockyard.server.domain.dto.req.TaskLogReq;
import com.dockyard.server.domain.dto.req.VersionDiffReq;
import com.dockyard.server.domain.dto.resp.TaskLogResp;
import com.dockyard.server.domain.dto.resp.BatchResultResp;
import com.dockyard.server.domain.dto.resp.TaskResp;
import com.dockyard.server.domain.dto.resp.TaskStepResp;
import com.dockyard.server.domain.dto.resp.VersionDiffResp;
import com.dockyard.server.domain.dto.resp.VersionTimelineResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.Map;

/**
 * Deploy task management endpoints
 */
@Slf4j
@Tag(name = "Deploy task management")
@RestController
@RequestMapping("/api/deploy")
@RequiredArgsConstructor
public class DeployTaskController {

    private final DeployTaskManager deployTaskManager;
    private final ContainerLogService containerLogService;

    @Operation(summary = "Create deploy tasks (multi-service batch supported)")
    @RequiresPermission(Permissions.DEPLOY_CREATE)
    @AuditLog(action = "task_create", targetType = "task", detail = "Deploy initiated", failureOnly = true)
    @PostMapping("/create")
    public Result<List<TaskResp>> create(@Valid @RequestBody DeployTaskCreateReq req) {
        return Result.success(deployTaskManager.createTasks(req));
    }

    @Operation(summary = "Roll back a service version")
    @RequiresPermission(Permissions.DEPLOY_CREATE)
    @AuditLog(action = "task_rollback", targetType = "task", detail = "Service version rollback", failureOnly = true)
    @PostMapping("/rollback")
    public Result<TaskResp> rollback(@Valid @RequestBody RollbackReq req) {
        return Result.success(deployTaskManager.rollback(req));
    }

    @Operation(summary = "Cross-env promotion (deploys to the target env using the source env's latest successful version)")
    @RequiresPermission(Permissions.DEPLOY_CREATE)
    @AuditLog(action = "task_promote", targetType = "task", detail = "Cross-env promotion", failureOnly = true)
    @PostMapping("/promote")
    public Result<TaskResp> promote(@Valid @RequestBody PromoteReq req) {
        return Result.success(deployTaskManager.promote(req));
    }

    @Operation(summary = "Task list (paged)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<TaskResp>> page(@Valid @RequestBody TaskListReq req) {
        return Result.success(deployTaskManager.page(req));
    }

    @Operation(summary = "Task detail")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/detail")
    public Result<TaskResp> detail(@Valid @RequestBody IdReq req) {
        return Result.success(deployTaskManager.detail(req.getId()));
    }

    @Operation(summary = "Task step status list (progress bar / history replay)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/steps")
    public Result<List<TaskStepResp>> steps(@Valid @RequestBody IdReq req) {
        return Result.success(deployTaskManager.listSteps(req.getId()));
    }

    @Operation(summary = "Cancel a task")
    @RequiresPermission(Permissions.DEPLOY_CANCEL)
    @AuditLog(action = "task_cancel", targetType = "task", detail = "Deploy task cancelled")
    @PostMapping("/cancel")
    public Result<Void> cancel(@Valid @RequestBody IdReq req) {
        deployTaskManager.cancel(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "Batch-cancel tasks (status checked per task; returns success/skip counts)")
    @RequiresPermission(Permissions.DEPLOY_CANCEL)
    @AuditLog(action = "task_batch_cancel", targetType = "task", detail = "Deploy tasks batch-cancelled")
    @PostMapping("/batch-cancel")
    public Result<BatchResultResp> batchCancel(@Valid @RequestBody TaskBatchReq req) {
        return Result.success(deployTaskManager.batchCancel(req));
    }

    @Operation(summary = "Batch-approve (applies to pending-approval tasks only, enqueued one by one)")
    @RequiresPermission(Permissions.DEPLOY_APPROVE)
    @AuditLog(action = "task_batch_approve", targetType = "task", detail = "Deploy tasks batch-approved")
    @PostMapping("/batch-approve")
    public Result<BatchResultResp> batchApprove(@Valid @RequestBody TaskBatchReq req) {
        return Result.success(deployTaskManager.batchApprove(req));
    }

    @Operation(summary = "Resume from failure point (based on the failed task's step snapshots, skipping succeeded steps)")
    @RequiresPermission(Permissions.DEPLOY_CREATE)
    @AuditLog(action = "task_retry", targetType = "task", detail = "Task retry from failure point", failureOnly = true)
    @PostMapping("/retry")
    public Result<TaskResp> retry(@Valid @RequestBody IdReq req) {
        return Result.success(deployTaskManager.retry(req.getId()));
    }

    @Operation(summary = "Approve a pending-approval task")
    @RequiresPermission(Permissions.DEPLOY_APPROVE)
    @AuditLog(action = "task_approve", targetType = "task", detail = "Deploy task approved", failureOnly = true)
    @PostMapping("/approve")
    public Result<TaskResp> approve(@Valid @RequestBody IdReq req) {
        return Result.success(deployTaskManager.approve(req.getId()));
    }

    @Operation(summary = "Reject a pending-approval task")
    @RequiresPermission(Permissions.DEPLOY_APPROVE)
    @AuditLog(action = "task_reject", targetType = "task", detail = "Deploy task rejected", failureOnly = true)
    @PostMapping("/reject")
    public Result<TaskResp> reject(@Valid @RequestBody RejectReq req) {
        return Result.success(deployTaskManager.reject(req));
    }

    @Operation(summary = "Deployed version history (for the rollback dropdown)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/history-tags")
    public Result<List<String>> historyTags(@Valid @RequestBody ServiceStatusReq req) {
        return Result.success(deployTaskManager.historyTags(req.getServerId(), req.getServiceId()));
    }

    @Operation(summary = "Version timeline (latest 100 successful deploys; diff/rollback entry)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/version-timeline")
    public Result<List<VersionTimelineResp>> versionTimeline(@Valid @RequestBody ServiceStatusReq req) {
        return Result.success(deployTaskManager.versionTimeline(req.getServerId(), req.getServiceId()));
    }

    @Operation(summary = "Version diff (step snapshot differences between two tasks)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/version-diff")
    public Result<VersionDiffResp> versionDiff(@Valid @RequestBody VersionDiffReq req) {
        return Result.success(deployTaskManager.versionDiff(req));
    }

    @Operation(summary = "Build-disk cleanup (dryRun=true returns a structured list of reclaimable images for selection; otherwise deletes by imageIds, optionally cleanCache/pruneUnused)")
    @RequiresPermission(Permissions.DEPLOY_CLEANUP)
    @AuditLog(action = "disk_cleanup", targetType = "server", detail = "Build machine disk cleanup", failureOnly = true)
    @PostMapping("/disk-cleanup")
    public Result<Map<String, Object>> diskCleanup(@RequestBody(required = false) DiskCleanupReq req) {
        DiskCleanupReq body = req == null ? new DiskCleanupReq() : req;
        Long serverId = body.getServerId();
        if (Boolean.TRUE.equals(body.getDryRun())) {
            return Result.success(deployTaskManager.scanDisk(serverId));
        }
        return Result.success(deployTaskManager.cleanupImages(serverId, body.getImageIds(),
                Boolean.TRUE.equals(body.getCleanCache()), Boolean.TRUE.equals(body.getPruneUnused())));
    }

    @Operation(summary = "Task log query (incremental pull from fromLine)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/logs")
    public Result<List<TaskLogResp>> logs(@Valid @RequestBody TaskLogReq req) {
        return Result.success(deployTaskManager.listLogs(req));
    }

    @Operation(summary = "Task live log stream (SSE; fromLine sets the replay start line)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @GetMapping(value = "/task/{id}/logs/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter streamLogs(@PathVariable("id") Long id,
                                 @RequestParam(value = "fromLine", required = false) Integer fromLine) {
        return deployTaskManager.streamLogs(id, fromLine);
    }

    @Operation(summary = "Service container status overview (runs docker compose ps on the given server)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/service-status")
    public Result<Map<String, Object>> serviceStatus(@Valid @RequestBody ServiceStatusReq req) {
        return Result.success(deployTaskManager.serviceStatus(req.getServerId(), req.getServiceId()));
    }

    @Operation(summary = "Lists service IDs successfully deployed on the given server (filter for the service status page)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/deployed-services")
    public Result<List<String>> deployedServices(@Valid @RequestBody ServerIdReq req) {
        return Result.success(deployTaskManager.deployedServiceIds(req.getServerId()));
    }

    @Operation(summary = "Container runtime log pull (docker compose logs --tail)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/container-logs")
    public Result<Map<String, Object>> containerLogs(@Valid @RequestBody ContainerLogReq req) {
        return Result.success(containerLogService.logs(req.getServerId(), req.getServiceId(), req.getTail()));
    }

    @Operation(summary = "Container runtime live log stream (SSE, docker compose logs -f)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @GetMapping(value = "/container-logs/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public SseEmitter containerLogStream(@RequestParam Long serverId, @RequestParam Long serviceId,
                                         @RequestParam(required = false) Integer tail) {
        return containerLogService.stream(serverId, serviceId, tail);
    }

    @Operation(summary = "Deploy preflight (env/dir/disk/mutex checks)")
    @RequiresPermission(Permissions.DEPLOY_CREATE)
    @PostMapping("/preflight")
    public Result<Map<String, Object>> preflight(@Valid @RequestBody PreflightReq req) {
        return Result.success(deployTaskManager.preflight(req.getServerId(), req.getServiceIds()));
    }

    @Operation(summary = "Workbench stats (today/time-window trends/success rate/top-5 failing services); days is the stats window in days, default 7")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/stats")
    public Result<Map<String, Object>> stats(@RequestBody(required = false) Map<String, Object> body) {
        int days = 7;
        if (body != null && body.get("days") != null) {
            Object raw = body.get("days");
            if (raw instanceof Number) {
                days = ((Number) raw).intValue();
            } else {
                try {
                    days = Integer.parseInt(String.valueOf(raw).trim());
                } catch (NumberFormatException ignored) {
                    // Invalid values fall back to the default 7 days
                }
            }
        }
        days = Math.max(1, Math.min(days, 90));
        return Result.success(deployTaskManager.stats(days));
    }
}
