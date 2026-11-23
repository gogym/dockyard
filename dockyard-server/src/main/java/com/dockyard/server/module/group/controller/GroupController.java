package com.dockyard.server.module.group.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.group.service.DeployGroupService;
import com.dockyard.server.domain.dto.req.GroupRunQueryReq;
import com.dockyard.server.domain.dto.req.GroupRerunReq;
import com.dockyard.server.domain.dto.req.GroupSaveReq;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.resp.GroupResp;
import com.dockyard.server.domain.dto.resp.GroupRunResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Service orchestration group management API
 */
@Slf4j
@Tag(name = "Service Orchestration Group")
@RestController
@RequestMapping("/api/group")
@RequiredArgsConstructor
public class GroupController {

    private final DeployGroupService groupService;

    @Operation(summary = "Group list (full)")
    @RequiresPermission(Permissions.GROUP_VIEW)
    @PostMapping("/list")
    public Result<List<GroupResp>> list() {
        return Result.success(groupService.list());
    }

    @Operation(summary = "Save a group (create/update; services in the group release serially in order)")
    @RequiresPermission(Permissions.GROUP_EDIT)
    @AuditLog(action = "group_save", targetType = "group", detail = "saved an orchestration group", failureOnly = true)
    @PostMapping("/save")
    public Result<GroupResp> save(@Valid @RequestBody GroupSaveReq req) {
        return Result.success(groupService.save(req));
    }

    @Operation(summary = "Delete a group (a group with an in-flight release cannot be deleted)")
    @RequiresPermission(Permissions.GROUP_DELETE)
    @AuditLog(action = "group_delete", targetType = "group", detail = "deleted an orchestration group", failureOnly = true)
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        groupService.delete(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "One-click release (services deploy serially in order; the next fires after the previous succeeds)")
    @RequiresPermission(Permissions.GROUP_PUBLISH)
    @AuditLog(action = "group_publish", targetType = "group", detail = "published an orchestration group", failureOnly = true)
    @PostMapping("/publish")
    public Result<GroupRunResp> publish(@Valid @RequestBody IdReq req) {
        return Result.success(groupService.publish(req.getId()));
    }

    @Operation(summary = "Release run list (latest 50, data source for progress polling)")
    @RequiresPermission(Permissions.GROUP_VIEW)
    @PostMapping("/runs")
    public Result<List<GroupRunResp>> runs(@Valid @RequestBody(required = false) GroupRunQueryReq req) {
        return Result.success(groupService.listRuns(req));
    }

    @Operation(summary = "Rerun a failed service (recreates the deploy task for the service at the given index of a run)")
    @RequiresPermission(Permissions.GROUP_PUBLISH)
    @AuditLog(action = "group_rerun", targetType = "group", detail = "reran a failed service of an orchestration group", failureOnly = true)
    @PostMapping("/rerun-item")
    public Result<Long> rerunItem(@Valid @RequestBody GroupRerunReq req) {
        return Result.success(groupService.rerunItem(req.getRunId(), req.getIndex()));
    }
}
