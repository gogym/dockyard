package com.dockyard.server.module.env.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.env.service.EnvService;
import com.dockyard.server.domain.dto.req.EnvSaveReq;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.ServiceEnvQueryReq;
import com.dockyard.server.domain.dto.req.ServiceEnvSaveReq;
import com.dockyard.server.domain.dto.resp.EnvResp;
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
 * Deploy environment management API (environment CRUD + service-by-environment config).
 */
@Slf4j
@Tag(name = "Deploy Environments")
@RestController
@RequestMapping("/api/env")
@RequiredArgsConstructor
public class EnvController {

    private final EnvService envService;

    @Operation(summary = "List environments (with lazy unfreeze during freeze periods)")
    @RequiresPermission(Permissions.ENV_VIEW)
    @PostMapping("/list")
    public Result<List<EnvResp>> list() {
        return Result.success(envService.list());
    }

    @Operation(summary = "Save environment (create or update; freeze period and publish window submitted together)")
    @RequiresPermission(Permissions.ENV_EDIT)
    @AuditLog(action = "env_save", targetType = "env", detail = "Save environment", failureOnly = true)
    @PostMapping("/save")
    public Result<EnvResp> save(@Valid @RequestBody EnvSaveReq req) {
        return Result.success(envService.save(req));
    }

    @Operation(summary = "Delete environment (rejected while referenced by servers or service configs)")
    @RequiresPermission(Permissions.ENV_DELETE)
    @AuditLog(action = "env_delete", targetType = "env", detail = "Delete environment", failureOnly = true)
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        envService.delete(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "List per-service environment config")
    @RequiresPermission(Permissions.SERVICE_VIEW)
    @PostMapping("/service-config/list")
    public Result<List<EnvResp.ServiceEnvItem>> serviceConfigList(@Valid @RequestBody ServiceEnvQueryReq req) {
        return Result.success(envService.listServiceEnv(req.getServiceId()));
    }

    @Operation(summary = "Save per-service environment config (full overwrite)")
    @RequiresPermission(Permissions.SERVICE_EDIT)
    @AuditLog(action = "service_env_save", targetType = "service", detail = "Save service environment config", failureOnly = true)
    @PostMapping("/service-config/save")
    public Result<Void> serviceConfigSave(@Valid @RequestBody ServiceEnvSaveReq req) {
        envService.saveServiceEnv(req);
        return Result.success(null);
    }
}
