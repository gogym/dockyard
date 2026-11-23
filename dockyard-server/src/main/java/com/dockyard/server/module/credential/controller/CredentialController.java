package com.dockyard.server.module.credential.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.credential.service.CredentialManager;
import com.dockyard.server.domain.dto.req.CredentialListReq;
import com.dockyard.server.domain.dto.req.CredentialSaveReq;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.resp.CredentialResp;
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
 * Deploy credential management
 */
@Slf4j
@Tag(name = "Deploy Credential Management")
@RestController
@RequestMapping("/api/credential")
public class CredentialController {

    @Autowired
    private CredentialManager credentialManager;

    @Operation(summary = "Credential list (paged)")
    @RequiresPermission(Permissions.CREDENTIAL_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<CredentialResp>> page(@Valid @RequestBody CredentialListReq req) {
        return Result.success(credentialManager.getList(req));
    }

    @Operation(summary = "Enabled credentials (dropdown of the step orchestrator)")
    @RequiresPermission(Permissions.CREDENTIAL_VIEW)
    @PostMapping("/list-enabled")
    public Result<List<CredentialResp>> listEnabled() {
        return Result.success(credentialManager.listEnabled());
    }

    @Operation(summary = "Create/update a credential")
    @RequiresPermission(Permissions.CREDENTIAL_EDIT)
    @AuditLog(action = "credential_save", targetType = "credential", detail = "created/updated a credential")
    @PostMapping("/save")
    public Result<CredentialResp> save(@Valid @RequestBody CredentialSaveReq req) {
        return Result.success(credentialManager.save(req));
    }

    @Operation(summary = "Delete a credential (rejected when referenced by pipelines)")
    @RequiresPermission(Permissions.CREDENTIAL_DELETE)
    @AuditLog(action = "credential_delete", targetType = "credential", detail = "deleted a credential")
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        credentialManager.delete(req.getId());
        return Result.success(null);
    }
}
