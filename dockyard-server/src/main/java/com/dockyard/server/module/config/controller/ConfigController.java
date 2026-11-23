package com.dockyard.server.module.config.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.config.service.ConfigPortabilityService;
import com.dockyard.server.domain.dto.req.ConfigImportReq;
import com.dockyard.server.domain.dto.resp.ConfigBundle;
import com.dockyard.server.domain.dto.resp.ConfigImportResult;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Config import/export
 */
@Slf4j
@Tag(name = "Config Import/Export")
@RestController
@RequestMapping("/api/config")
@RequiredArgsConstructor
public class ConfigController {

    private final ConfigPortabilityService configPortabilityService;

    @Operation(summary = "Export config (sanitized JSON bundle)")
    @RequiresPermission(Permissions.CONFIG_EXPORT)
    @PostMapping("/export")
    public Result<ConfigBundle> export() {
        return Result.success(configPortabilityService.export());
    }

    @Operation(summary = "Import config (idempotent; dryRun=true previews the diff without persisting)")
    @RequiresPermission(Permissions.CONFIG_IMPORT)
    @AuditLog(action = "config_import", targetType = "config", detail = "imported config", failureOnly = true)
    @PostMapping("/import")
    public Result<ConfigImportResult> importConfig(@Valid @RequestBody ConfigImportReq req) {
        return Result.success(configPortabilityService.importBundle(req));
    }
}
