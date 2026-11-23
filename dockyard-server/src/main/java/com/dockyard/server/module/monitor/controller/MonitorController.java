package com.dockyard.server.module.monitor.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.monitor.service.ResourceMonitorService;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.MonitorHistoryReq;
import com.dockyard.server.domain.dto.resp.MonitorMetricResp;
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
 * Server resource monitoring.
 */
@Slf4j
@Tag(name = "Server Resource Monitoring")
@RestController
@RequestMapping("/api/monitor")
@RequiredArgsConstructor
public class MonitorController {

    private final ResourceMonitorService resourceMonitorService;

    @Operation(summary = "Collect resource metrics in real time")
    @RequiresPermission(Permissions.MONITOR_VIEW)
    @PostMapping("/realtime")
    public Result<MonitorMetricResp> realtime(@Valid @RequestBody IdReq req) {
        return Result.success(resourceMonitorService.realtime(req.getId()));
    }

    @Operation(summary = "Query historical resource metrics")
    @RequiresPermission(Permissions.MONITOR_VIEW)
    @PostMapping("/history")
    public Result<List<MonitorMetricResp>> history(@Valid @RequestBody MonitorHistoryReq req) {
        return Result.success(resourceMonitorService.history(req));
    }
}
