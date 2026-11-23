package com.dockyard.server.module.audit.controller;

import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.domain.dto.req.AuditListReq;
import com.dockyard.server.domain.dto.resp.AuditResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.io.IOException;

/**
 * Operation audit log API.
 */
@Tag(name = "Operation Audit")
@RestController
@RequestMapping("/api/audit")
@RequiredArgsConstructor
public class AuditController {

    private final AuditService auditService;

    @Operation(summary = "Query audit logs (paged)")
    @RequiresPermission(Permissions.AUDIT_VIEW)
    @PostMapping("/page")
    public Result<PageInfo<AuditResp>> page(@Valid @RequestBody AuditListReq req) {
        return Result.success(auditService.page(req));
    }

    @Operation(summary = "Export audit logs as CSV")
    @RequiresPermission(Permissions.AUDIT_EXPORT)
    @PostMapping("/export")
    public void export(@Valid @RequestBody AuditListReq req, HttpServletResponse response) throws IOException {
        response.setContentType("text/csv; charset=UTF-8");
        response.setCharacterEncoding("UTF-8");
        String filename = "audit_" + System.currentTimeMillis() + ".csv";
        response.setHeader("Content-Disposition", "attachment; filename=\"" + filename + "\"");
        auditService.writeCsv(req, response.getOutputStream());
    }
}
