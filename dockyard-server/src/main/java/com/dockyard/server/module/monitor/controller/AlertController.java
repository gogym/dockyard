package com.dockyard.server.module.monitor.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.monitor.service.AlertRuleService;
import com.dockyard.server.domain.dto.req.AlertLogQueryReq;
import com.dockyard.server.domain.dto.req.AlertRuleSaveReq;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.resp.AlertLogResp;
import com.dockyard.server.domain.dto.resp.AlertRuleResp;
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
 * Monitor threshold alert API (rule CRUD + alert records)
 */
@Slf4j
@Tag(name = "Monitor Threshold Alert")
@RestController
@RequestMapping("/api/alert")
@RequiredArgsConstructor
public class AlertController {

    private final AlertRuleService alertRuleService;

    @Operation(summary = "Alert rule list")
    @RequiresPermission(Permissions.MONITOR_VIEW)
    @PostMapping("/rule/list")
    public Result<List<AlertRuleResp>> ruleList() {
        return Result.success(alertRuleService.listRules());
    }

    @Operation(summary = "Save alert rule (create/update)")
    @RequiresPermission(Permissions.MONITOR_EDIT)
    @AuditLog(action = "alert_rule_save", targetType = "alert_rule", detail = "saved an alert rule")
    @PostMapping("/rule/save")
    public Result<AlertRuleResp> ruleSave(@Valid @RequestBody AlertRuleSaveReq req) {
        return Result.success(alertRuleService.saveRule(req));
    }

    @Operation(summary = "Delete alert rule")
    @RequiresPermission(Permissions.MONITOR_EDIT)
    @AuditLog(action = "alert_rule_delete", targetType = "alert_rule", detail = "deleted an alert rule")
    @PostMapping("/rule/delete")
    public Result<Void> ruleDelete(@Valid @RequestBody IdReq req) {
        alertRuleService.deleteRule(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "Alert record list (descending by time)")
    @RequiresPermission(Permissions.MONITOR_VIEW)
    @PostMapping("/log/list")
    public Result<List<AlertLogResp>> logList(@Valid @RequestBody AlertLogQueryReq req) {
        return Result.success(alertRuleService.listLogs(req));
    }
}
