package com.dockyard.server.module.role.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.role.service.DeployRoleManager;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.RoleListReq;
import com.dockyard.server.domain.dto.req.RoleSaveReq;
import com.dockyard.server.domain.dto.resp.RoleResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;

/**
 * Deploy platform role management API (RBAC).
 */
@Tag(name = "Role Management")
@RestController
@RequestMapping("/api/role")
@RequiredArgsConstructor
public class DeployRoleController {

    private final DeployRoleManager roleManager;

    @Operation(summary = "List roles (paged)")
    @RequiresPermission(Permissions.ROLE_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<RoleResp>> page(@Valid @RequestBody RoleListReq req) {
        return Result.success(roleManager.page(req));
    }

    @Operation(summary = "All enabled roles (for user role assignment dropdowns)")
    @RequiresPermission({Permissions.ROLE_VIEW, Permissions.USER_EDIT})
    @PostMapping("/list-enabled")
    public Result<List<RoleResp>> listEnabled() {
        return Result.success(roleManager.listEnabled());
    }

    @Operation(summary = "Permission catalog (for the authorization UI)")
    @RequiresPermission({Permissions.ROLE_VIEW, Permissions.USER_EDIT})
    @PostMapping("/permissions")
    public Result<List<Map<String, String>>> permissions() {
        List<Map<String, String>> catalog = roleManager.catalog().stream()
                .map(item -> Map.of("group", item.group(), "code", item.code(), "label", item.label()))
                .toList();
        return Result.success(catalog);
    }

    @Operation(summary = "Create or update role")
    @RequiresPermission(Permissions.ROLE_EDIT)
    @AuditLog(action = "role_save", targetType = "role", detail = "Create or update role")
    @PostMapping("/save")
    public Result<RoleResp> save(@Valid @RequestBody RoleSaveReq req) {
        return Result.success(roleManager.save(req));
    }

    @Operation(summary = "Delete role")
    @RequiresPermission(Permissions.ROLE_DELETE)
    @AuditLog(action = "role_delete", targetType = "role", detail = "Delete role")
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        roleManager.delete(req.getId());
        return Result.success(null);
    }
}
