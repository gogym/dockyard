package com.dockyard.server.module.repo.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.repo.service.GitRepoService;
import com.dockyard.server.domain.dto.req.RepoCommitReq;
import com.dockyard.server.domain.dto.req.RepoDiffReq;
import com.dockyard.server.domain.dto.req.RepoRefReq;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.extern.slf4j.Slf4j;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import jakarta.validation.Valid;
import java.util.Map;

/**
 * Read-only source repository API: branches/tags, commit history, commit detail, diff.
 * The repository comes from the service pipeline's git_checkout step config; credentials
 * reuse the credential store; no write operations at any point.
 */
@Slf4j
@Validated
@Tag(name = "Source Repository")
@RestController
@RequestMapping("/api/repo")
public class RepoController {

    private final GitRepoService gitRepoService;

    public RepoController(GitRepoService gitRepoService) {
        this.gitRepoService = gitRepoService;
    }

    @Operation(summary = "Branches and tags (ls-remote against the remote, briefly cached)")
    @RequiresPermission(Permissions.REPO_VIEW)
    @PostMapping("/refs")
    public Result<Map<String, Object>> refs(@Valid @RequestBody RepoRefReq req) {
        return Result.success(gitRepoService.refs(req.getServiceId(), Boolean.TRUE.equals(req.getForce())));
    }

    @Operation(summary = "Commit history (latest N commits)")
    @RequiresPermission(Permissions.REPO_VIEW)
    @PostMapping("/commits")
    public Result<Map<String, Object>> commits(@Valid @RequestBody RepoRefReq req) {
        return Result.success(gitRepoService.commits(req.getServiceId(), req.getRef(), req.getLimit()));
    }

    @Operation(summary = "Commit detail (info + changed content)")
    @RequiresPermission(Permissions.REPO_VIEW)
    @PostMapping("/commit")
    public Result<Map<String, Object>> commit(@Valid @RequestBody RepoCommitReq req) {
        return Result.success(gitRepoService.commitDetail(req.getServiceId(), req.getSha()));
    }

    @Operation(summary = "Changes between two commits/branches/tags")
    @RequiresPermission(Permissions.REPO_VIEW)
    @PostMapping("/diff")
    public Result<Map<String, Object>> diff(@Valid @RequestBody RepoDiffReq req) {
        return Result.success(gitRepoService.diff(req.getServiceId(), req.getFrom(), req.getTo()));
    }
}
