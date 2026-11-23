package com.dockyard.server.module.deploy.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.deploy.service.DoraReportService;
import com.dockyard.server.domain.dto.req.DoraReportReq;
import com.dockyard.server.domain.dto.resp.DoraReportResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Deploy efficiency report API (DORA metric aggregation)
 */
@Slf4j
@Tag(name = "Deploy Efficiency Report")
@RestController
@RequestMapping("/api/report")
@RequiredArgsConstructor
public class ReportController {

    private final DoraReportService doraReportService;

    @Operation(summary = "Deploy efficiency report (deployment frequency / success rate / average cost / MTTR)")
    @RequiresPermission(Permissions.DEPLOY_VIEW)
    @PostMapping("/dora")
    public Result<DoraReportResp> dora(@RequestBody DoraReportReq req) {
        return Result.success(doraReportService.report(req == null ? new DoraReportReq() : req));
    }
}
