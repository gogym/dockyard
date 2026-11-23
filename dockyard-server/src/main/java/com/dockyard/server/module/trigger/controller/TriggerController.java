package com.dockyard.server.module.trigger.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.trigger.service.TriggerMonitorService;
import com.dockyard.server.domain.dto.req.TriggerFireReq;
import com.dockyard.server.domain.dto.req.TriggerLogPageReq;
import com.dockyard.server.domain.dto.resp.TriggerLogResp;
import com.dockyard.server.domain.dto.resp.TriggerScheduleResp;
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
 * Trigger monitor center
 */
@Slf4j
@Tag(name = "Trigger Monitor Center")
@RestController
@RequestMapping("/api/trigger")
@RequiredArgsConstructor
public class TriggerController {

    private final TriggerMonitorService triggerMonitorService;

    @Operation(summary = "Trigger log page query")
    @RequiresPermission(Permissions.TRIGGER_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<TriggerLogResp>> page(@Valid @RequestBody TriggerLogPageReq req) {
        return Result.success(triggerMonitorService.page(req));
    }

    @Operation(summary = "Trigger configs and next fire times")
    @RequiresPermission(Permissions.TRIGGER_VIEW)
    @PostMapping("/schedules")
    public Result<List<TriggerScheduleResp>> schedules() {
        return Result.success(triggerMonitorService.schedules());
    }

    @Operation(summary = "Manually fire a deployment")
    @RequiresPermission(Permissions.TRIGGER_FIRE)
    @AuditLog(action = "trigger_fire", targetType = "service", detail = "manually fired a deployment from the trigger center")
    @PostMapping("/fire")
    public Result<TriggerLogResp> fire(@Valid @RequestBody TriggerFireReq req) {
        return Result.success(triggerMonitorService.fire(req));
    }
}
