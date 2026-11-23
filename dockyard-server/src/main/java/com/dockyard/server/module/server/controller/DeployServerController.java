package com.dockyard.server.module.server.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.LocalRediscoverReq;
import com.dockyard.server.domain.dto.req.LocalServerReq;
import com.dockyard.server.domain.dto.req.ServerListReq;
import com.dockyard.server.domain.dto.req.ServerIdReq;
import com.dockyard.server.domain.dto.req.ServerSaveReq;
import com.dockyard.server.domain.dto.req.ServerTestReq;
import com.dockyard.server.domain.dto.resp.LocalDetectResp;
import com.dockyard.server.domain.dto.resp.ServerDeleteCheckResp;
import com.dockyard.server.domain.dto.resp.ServerResp;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.module.server.service.HostEnvironmentService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;
/**
 * Target server management
 */
@Slf4j
@Tag(name = "Target Server Management")
@RestController
@RequestMapping("/api/server")
public class DeployServerController {

    /** JSON key for "success" in the SSH connectivity test response (frontend/backend contract, not task-status semantics) */
    private static final String SSH_TEST_OK_KEY = "success";

    @Autowired
    private DeployServerManager deployServerManager;

    @Autowired
    private HostEnvironmentService hostEnvironmentService;

    @Operation(summary = "Server list (paged)")
    @RequiresPermission(Permissions.SERVER_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<ServerResp>> page(@Valid @RequestBody ServerListReq req) {
        return Result.success(deployServerManager.getList(req));
    }

    @Operation(summary = "Create/update server")
    @RequiresPermission(Permissions.SERVER_EDIT)
    @AuditLog(action = "server_save", targetType = "server", detail = "Create/update server")
    @PostMapping("/save")
    public Result<ServerResp> save(@Valid @RequestBody ServerSaveReq req) {
        return Result.success(deployServerManager.save(req));
    }

    @Operation(summary = "Delete server")
    @RequiresPermission(Permissions.SERVER_DELETE)
    @AuditLog(action = "server_delete", targetType = "server", detail = "Delete server")
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        deployServerManager.delete(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "Pre-delete reference check (services referencing it and owned toolchain counts, for the confirmation dialog)")
    @RequiresPermission(Permissions.SERVER_DELETE)
    @PostMapping("/delete-check")
    public Result<ServerDeleteCheckResp> deleteCheck(@Valid @RequestBody IdReq req) {
        return Result.success(deployServerManager.deleteCheck(req.getId()));
    }

    @Operation(summary = "SSH connectivity test")
    @RequiresPermission(Permissions.SERVER_EDIT)
    @AuditLog(action = "server_test_ssh", targetType = "server", detail = "SSH connectivity test (saved server)")
    @PostMapping("/test-ssh")
    public Result<Map<String, Object>> testSsh(@Valid @RequestBody IdReq req) {
        boolean ok = deployServerManager.testSsh(req.getId());
        return Result.success(Map.of(SSH_TEST_OK_KEY, ok));
    }

    /**
     * SSH connectivity test by request params: the body may specify any host/port/credentials, equivalent to a
     * server-initiated intranet connection primitive, so it is gated as a write operation (SERVER_EDIT) and
     * restricted to users with server edit permission.
     * <p>
     * The audit entry records only the target host and request path: the aspect resolves the target name via a
     * fixed getter (getHost() here) without reflecting over other fields, so credential plaintext never reaches
     * the audit table
     */
    @Operation(summary = "SSH connectivity test (by params, testable before saving)")
    @RequiresPermission(Permissions.SERVER_EDIT)
    @AuditLog(action = "server_test_ssh_params", targetType = "server", detail = "SSH connectivity test (by params)")
    @PostMapping("/test-ssh-params")
    public Result<Map<String, Object>> testSshByParams(@Valid @RequestBody ServerTestReq req) {
        boolean ok = deployServerManager.testSshByParams(req);
        return Result.success(Map.of(SSH_TEST_OK_KEY, ok));
    }

    @Operation(summary = "Build environment check (platform host or a specified build server; the platform host is not SSH-based)")
    // The remote branch runs probe commands on the target machine, a write-side operation; view is for read-only listing only
    @RequiresPermission(Permissions.SERVER_EDIT)
    @PostMapping("/host/check-env")
    public Result<Map<String, Object>> checkHostEnv(@RequestBody(required = false) ServerIdReq req) {
        Map<String, ?> env = hostEnvironmentService.checkEnv(req == null ? null : req.getServerId());
        return Result.success(Map.copyOf(env));
    }

    /**
     * Local detection: echoes hostname, OS and all NIC IPv4 addresses (including intranet ranges), a network
     * information probe primitive. Together with /local/save it forms the "add platform host" flow,
     * gated by SERVER_EDIT.
     */
    @Operation(summary = "Platform host detection (host info + candidate intranet IPs)")
    @RequiresPermission(Permissions.SERVER_EDIT)
    @PostMapping("/local/detect")
    public Result<LocalDetectResp> detectLocal() {
        return Result.success(deployServerManager.detectLocal());
    }

    @Operation(summary = "Add platform host record (host selected from detection candidates)")
    @RequiresPermission(Permissions.SERVER_EDIT)
    @AuditLog(action = "server_save", targetType = "server", detail = "Add platform host record")
    @PostMapping("/local/save")
    public Result<ServerResp> addLocal(@Valid @RequestBody LocalServerReq req) {
        return Result.success(deployServerManager.addLocal(req));
    }

    @Operation(summary = "Re-detect platform host (refresh host and detection remark after environment changes)")
    @RequiresPermission(Permissions.SERVER_EDIT)
    @AuditLog(action = "server_save", targetType = "server", detail = "Re-detect platform host")
    @PostMapping("/local/rediscover")
    public Result<ServerResp> rediscover(@Valid @RequestBody LocalRediscoverReq req) {
        return Result.success(deployServerManager.rediscover(req));
    }
}
