package com.dockyard.server.module.toolchain.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.domain.dto.req.BaseEnvDetectReq;
import com.dockyard.server.domain.dto.req.BaseEnvInstallReq;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.ToolchainBatchAddReq;
import com.dockyard.server.domain.dto.req.ToolchainDeleteReq;
import com.dockyard.server.domain.dto.req.ToolchainDetectReq;
import com.dockyard.server.domain.dto.req.ToolchainListReq;
import com.dockyard.server.domain.dto.req.ToolchainSaveReq;
import com.dockyard.server.domain.dto.req.ToolchainVerifyReq;
import com.dockyard.server.domain.dto.resp.BaseEnvItemResp;
import com.dockyard.server.domain.dto.resp.BaseEnvMachineResp;
import com.dockyard.server.domain.dto.resp.BaseEnvStatusResp;
import com.dockyard.server.domain.dto.resp.ToolchainDetectResp;
import com.dockyard.server.domain.dto.resp.ToolchainReProbeResultResp;
import com.dockyard.server.domain.dto.resp.ToolchainResp;
import com.dockyard.server.domain.dto.resp.ToolchainUsageResp;
import com.dockyard.server.domain.dto.resp.ToolchainVerifyResp;
import com.dockyard.server.module.toolchain.service.BaseEnvService;
import com.dockyard.server.module.toolchain.service.ToolchainManager;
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

/**
 * Build toolchain management (JDK/Maven/Node/Gradle etc. on host machines)
 */
@Slf4j
@Tag(name = "Build Toolchains")
@RestController
@RequestMapping("/api/toolchain")
public class ToolchainController {

    @Autowired
    private ToolchainManager toolchainManager;

    @Autowired
    private BaseEnvService baseEnvService;

    @Operation(summary = "List toolchains (paged)")
    @RequiresPermission(Permissions.TOOLCHAIN_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<ToolchainResp>> page(@Valid @RequestBody ToolchainListReq req) {
        return Result.success(toolchainManager.getList(req));
    }

    @Operation(summary = "Create or update toolchain (version auto-probed on save)")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/save")
    public Result<ToolchainResp> save(@Valid @RequestBody ToolchainSaveReq req) {
        return Result.success(toolchainManager.save(req));
    }

    @Operation(summary = "Delete toolchain (force=true also cleans service step references and returns affected service names)")
    @RequiresPermission(Permissions.TOOLCHAIN_DELETE)
    @PostMapping("/delete")
    public Result<List<String>> delete(@Valid @RequestBody ToolchainDeleteReq req) {
        return Result.success(toolchainManager.delete(req.getId(), Boolean.TRUE.equals(req.getForce())));
    }

    @Operation(summary = "Re-probe toolchain version")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/re-probe")
    public Result<ToolchainResp> reProbe(@Valid @RequestBody IdReq req) {
        return Result.success(toolchainManager.reProbe(req.getId()));
    }

    @Operation(summary = "Verify install directory before save (trial probe on the owning machine; returns the failure reason)")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/verify")
    public Result<ToolchainVerifyResp> verify(@RequestBody ToolchainVerifyReq req) {
        return Result.success(toolchainManager.verify(req));
    }

    @Operation(summary = "Auto-detect toolchains (platform host or a given build machine)")
    // Detection runs commands on the target machine and requires the same permission as verify/batch-add; view is for read-only listing
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/detect")
    public Result<List<ToolchainDetectResp>> detect(@RequestBody ToolchainDetectReq req) {
        return Result.success(toolchainManager.detect(req));
    }

    @Operation(summary = "Batch-adopt detected toolchains")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/batch-add")
    public Result<List<ToolchainResp>> batchAdd(@Valid @RequestBody ToolchainBatchAddReq req) {
        return Result.success(toolchainManager.batchAdd(req));
    }

    @Operation(summary = "All enabled toolchains (for dropdowns)")
    @RequiresPermission(Permissions.TOOLCHAIN_VIEW)
    @PostMapping("/list-enabled")
    public Result<List<ToolchainResp>> listEnabled() {
        return Result.success(toolchainManager.listEnabled());
    }

    @Operation(summary = "Probe base environment (Git/Docker/Compose/Git Bash on the platform host or a given build machine)")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/base-env/detect")
    public Result<List<BaseEnvItemResp>> baseEnvDetect(@RequestBody BaseEnvDetectReq req) {
        return Result.success(baseEnvService.detect(req.getServerId()));
    }

    @Operation(summary = "One-click base environment install (platform host only, async in background)")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/base-env/install")
    public Result<BaseEnvStatusResp> baseEnvInstall(@RequestBody BaseEnvInstallReq req) {
        return Result.success(baseEnvService.install(req));
    }

    @Operation(summary = "Query base environment install status (polling)")
    @RequiresPermission(Permissions.TOOLCHAIN_VIEW)
    @PostMapping("/base-env/install-status")
    public Result<BaseEnvStatusResp> baseEnvInstallStatus(@RequestBody BaseEnvInstallReq req) {
        return Result.success(baseEnvService.installStatus(req.getKey()));
    }

    @Operation(summary = "Probe base environment on all machines (platform host + enabled build machines, for health cards)")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/base-env/detect-all")
    public Result<List<BaseEnvMachineResp>> baseEnvDetectAll() {
        return Result.success(baseEnvService.detectAll());
    }

    @Operation(summary = "Toolchain usage map (which services reference it, to prevent accidental deletion)")
    @RequiresPermission(Permissions.TOOLCHAIN_VIEW)
    @PostMapping("/usage")
    public Result<List<ToolchainUsageResp>> usage() {
        return Result.success(toolchainManager.usage());
    }

    @Operation(summary = "Re-probe all enabled toolchains in batch (concurrency 4)")
    @RequiresPermission(Permissions.TOOLCHAIN_EDIT)
    @PostMapping("/re-probe-all")
    public Result<List<ToolchainReProbeResultResp>> reProbeAll() {
        return Result.success(toolchainManager.reProbeAll());
    }
}
