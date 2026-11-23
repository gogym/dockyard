package com.dockyard.server.module.token.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.LoginOnly;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.token.service.ApiTokenService;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.TokenCreateReq;
import com.dockyard.server.domain.dto.resp.TokenCreatedResp;
import com.dockyard.server.domain.dto.resp.TokenResp;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * Personal API Token management (self-service: login only, no permission points required)
 * <p>
 * Paths live under /api/auth; the token itself cannot access them (blocked by the interceptor).
 */
@Slf4j
@Tag(name = "Personal API Token")
@RestController
@RequestMapping("/api/auth/token")
@RequiredArgsConstructor
public class ApiTokenController {

    private final ApiTokenService apiTokenService;

    @Operation(summary = "My token list")
    @LoginOnly
    @GetMapping("/list")
    public Result<List<TokenResp>> list() {
        return Result.success(apiTokenService.listMine());
    }

    @Operation(summary = "Create a token (plaintext returned only once)")
    @LoginOnly
    @AuditLog(action = "api_token_create", targetType = "token", detail = "created an API token")
    @PostMapping("/create")
    public Result<TokenCreatedResp> create(@Valid @RequestBody TokenCreateReq req) {
        return Result.success(apiTokenService.create(req));
    }

    @Operation(summary = "Revoke a token (owner only)")
    @LoginOnly
    @AuditLog(action = "api_token_revoke", targetType = "token", detail = "revoked an API token")
    @PostMapping("/revoke")
    public Result<Void> revoke(@Valid @RequestBody IdReq req) {
        apiTokenService.revoke(req.getId());
        return Result.success(null);
    }
}
