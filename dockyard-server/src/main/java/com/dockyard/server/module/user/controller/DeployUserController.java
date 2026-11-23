package com.dockyard.server.module.user.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.user.service.DeployUserManager;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.UserListReq;
import com.dockyard.server.domain.dto.req.UserPasswordReq;
import com.dockyard.server.domain.dto.req.UserSaveReq;
import com.dockyard.server.domain.dto.resp.UserResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Deploy platform user management API (RBAC).
 */
@Tag(name = "User Management")
@RestController
@RequestMapping("/api/user")
@RequiredArgsConstructor
public class DeployUserController {

    private final DeployUserManager userManager;

    @Operation(summary = "List users (paged)")
    @RequiresPermission(Permissions.USER_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<UserResp>> page(@Valid @RequestBody UserListReq req) {
        return Result.success(userManager.page(req));
    }

    @Operation(summary = "Create or update user")
    @RequiresPermission(Permissions.USER_EDIT)
    @AuditLog(action = "user_save", targetType = "user", detail = "Create or update user")
    @PostMapping("/save")
    public Result<UserResp> save(@Valid @RequestBody UserSaveReq req) {
        return Result.success(userManager.save(req));
    }

    @Operation(summary = "Reset user password")
    @RequiresPermission(Permissions.USER_EDIT)
    @AuditLog(action = "user_reset_password", targetType = "user", detail = "Reset user password")
    @PostMapping("/reset-password")
    public Result<Void> resetPassword(@Valid @RequestBody UserPasswordReq req) {
        userManager.resetPassword(req);
        return Result.success(null);
    }

    @Operation(summary = "Delete user")
    @RequiresPermission(Permissions.USER_DELETE)
    @AuditLog(action = "user_delete", targetType = "user", detail = "Delete user")
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        userManager.delete(req.getId());
        return Result.success(null);
    }
}
