package com.dockyard.server.module.service.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.deploy.engine.DeployCronScheduler;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.ServiceBatchStatusReq;
import com.dockyard.server.domain.dto.req.ServiceListReq;
import com.dockyard.server.domain.dto.req.ServiceSaveReq;
import com.dockyard.server.domain.dto.resp.ServiceResp;
import com.dockyard.server.module.service.service.DeployServiceManager;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Deployable service catalog management.
 */
@Slf4j
@Tag(name = "Service Catalog")
@RestController
@RequestMapping("/api/service")
public class DeployServiceController {

    @Autowired
    private DeployServiceManager deployServiceManager;

    @Autowired
    private DeployCronScheduler deployCronScheduler;

    @Operation(summary = "List services (paged)")
    @RequiresPermission(Permissions.SERVICE_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<ServiceResp>> page(@Valid @RequestBody ServiceListReq req) {
        return Result.success(deployServiceManager.getList(req));
    }

    @Operation(summary = "Enabled services (deploy center dropdown)")
    @RequiresPermission(Permissions.SERVICE_VIEW)
    @PostMapping("/list-enabled")
    public Result<List<ServiceResp>> listEnabled() {
        return Result.success(deployServiceManager.listEnabled());
    }

    @Operation(summary = "Create or update service")
    @RequiresPermission(Permissions.SERVICE_EDIT)
    @PostMapping("/save")
    public Result<ServiceResp> save(@Valid @RequestBody ServiceSaveReq req) {
        return Result.success(deployServiceManager.save(req));
    }

    @Operation(summary = "Delete service")
    @RequiresPermission(Permissions.SERVICE_DELETE)
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        deployServiceManager.delete(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "Copy service orchestration")
    @RequiresPermission(Permissions.SERVICE_EDIT)
    @PostMapping("/copy")
    public Result<ServiceResp> copy(@Valid @RequestBody IdReq req) {
        return Result.success(deployServiceManager.copy(req.getId()));
    }

    @Operation(summary = "Batch enable/disable")
    @RequiresPermission(Permissions.SERVICE_EDIT)
    @PostMapping("/batch-status")
    public Result<Void> batchStatus(@Valid @RequestBody ServiceBatchStatusReq req) {
        deployServiceManager.batchStatus(req);
        return Result.success(null);
    }

    @Operation(summary = "Regenerate webhook trigger token (old URL invalidates immediately)")
    @RequiresPermission(Permissions.SERVICE_EDIT)
    @AuditLog(action = "service_webhook_rotate", targetType = "service", detail = "Rotate webhook trigger token")
    @PostMapping("/webhook-token")
    public Result<ServiceResp> regenerateWebhookToken(@Valid @RequestBody IdReq req) {
        return Result.success(deployServiceManager.regenerateWebhookToken(req.getId()));
    }

    @Operation(summary = "Reveal webhook trigger token (list and detail return masks only; fetch plain text on demand to copy callback URLs)")
    @RequiresPermission(Permissions.SERVICE_EDIT)
    @AuditLog(action = "service_webhook_reveal", targetType = "service", detail = "Reveal webhook trigger token")
    @PostMapping("/webhook-token/reveal")
    public Result<Map<String, String>> revealWebhookToken(@Valid @RequestBody IdReq req) {
        String token = deployServiceManager.revealWebhookToken(req.getId());
        return Result.success(Map.of("webhookToken", token == null ? "" : token));
    }

    @Operation(summary = "Run scheduled build once now (using the service cron deploy params)")
    // This endpoint actually starts a deploy task; granting service:edit here would mean
    // "edit config = publish", so the deploy permission must be held separately
    // (same gate as /deploy/create)
    @RequiresPermission(Permissions.DEPLOY_CREATE)
    @AuditLog(action = "service_cron_run", targetType = "service", detail = "Run scheduled build once now")
    @PostMapping("/cron-run")
    public Result<Void> cronRun(@Valid @RequestBody IdReq req) {
        deployCronScheduler.triggerNow(req.getId());
        return Result.success(null);
    }

}
