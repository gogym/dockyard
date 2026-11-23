package com.dockyard.server.module.monitor.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.monitor.service.HealthPatrolService;
import com.dockyard.server.domain.dto.req.PatrolQueryReq;
import com.dockyard.server.domain.dto.resp.PatrolResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Service health patrol API (result query + manual patrol)
 */
@Slf4j
@Tag(name = "Service Health Patrol")
@RestController
@RequestMapping("/api/patrol")
@RequiredArgsConstructor
public class PatrolController {

    private final HealthPatrolService healthPatrolService;

    @Operation(summary = "Patrol result list (descending by time)")
    @RequiresPermission(Permissions.MONITOR_VIEW)
    @PostMapping("/list")
    public Result<List<PatrolResp>> list(@RequestBody(required = false) PatrolQueryReq req) {
        return Result.success(healthPatrolService.list(req));
    }

    @Operation(summary = "Manually trigger a full patrol")
    @RequiresPermission(Permissions.MONITOR_EDIT)
    @AuditLog(action = "patrol_run", targetType = "patrol", detail = "manually triggered a health patrol")
    @PostMapping("/run")
    public Result<Integer> run() {
        return Result.success(healthPatrolService.patrolAll());
    }
}
