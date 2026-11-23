package com.dockyard.server.module.deploy.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.auth.RequiresPermission;
import com.dockyard.server.module.audit.annotation.AuditLog;
import com.dockyard.server.module.deploy.engine.NotifyService;
import com.dockyard.server.module.deploy.service.NotifyChannelManager;
import com.dockyard.server.domain.entity.DeployNotifyChannel;
import com.dockyard.server.domain.dto.req.IdReq;
import com.dockyard.server.domain.dto.req.NotifyChannelSaveReq;
import com.dockyard.server.domain.dto.req.NotifyChannelTestReq;
import com.dockyard.server.domain.dto.resp.NotifyChannelResp;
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
import java.util.Map;

/**
 * Global notification channel API (list / save / delete / test send / reveal secrets).
 */
@Slf4j
@Tag(name = "Global Notification Channels")
@RestController
@RequestMapping("/api/notify/channel")
@RequiredArgsConstructor
public class NotifyChannelController {

    private final NotifyChannelManager channelManager;
    private final NotifyService notifyService;

    @Operation(summary = "List notification channels (including disabled)")
    @RequiresPermission(Permissions.NOTIFY_VIEW)
    @PostMapping("/list")
    public Result<List<NotifyChannelResp>> list() {
        return Result.success(channelManager.list());
    }

    @Operation(summary = "Save notification channel (create or update)")
    @RequiresPermission(Permissions.NOTIFY_EDIT)
    @AuditLog(action = "notify_channel_save", targetType = "notify_channel", detail = "Save notification channel")
    @PostMapping("/save")
    public Result<NotifyChannelResp> save(@Valid @RequestBody NotifyChannelSaveReq req) {
        return Result.success(channelManager.save(req));
    }

    @Operation(summary = "Reveal channel secret plain text (list and save responses return masks only; fetch plain text on demand when editing)")
    @RequiresPermission(Permissions.NOTIFY_EDIT)
    @AuditLog(action = "notify_channel_reveal", targetType = "notify_channel", detail = "Reveal notification channel secret")
    @PostMapping("/reveal")
    public Result<Map<String, String>> reveal(@Valid @RequestBody IdReq req) {
        return Result.success(channelManager.revealConfig(req.getId()));
    }

    @Operation(summary = "Delete notification channel (rejected while referenced by services)")
    @RequiresPermission(Permissions.NOTIFY_EDIT)
    @AuditLog(action = "notify_channel_delete", targetType = "notify_channel", detail = "Delete notification channel")
    @PostMapping("/delete")
    public Result<Void> delete(@Valid @RequestBody IdReq req) {
        channelManager.delete(req.getId());
        return Result.success(null);
    }

    @Operation(summary = "Send test message (saved channel by ID, or in-progress by type + params)")
    @RequiresPermission(Permissions.NOTIFY_EDIT)
    @PostMapping("/test")
    public Result<Void> test(@Valid @RequestBody NotifyChannelTestReq req) {
        String type;
        Map<String, String> config;
        if (req.getId() != null) {
            DeployNotifyChannel channel = channelManager.getById(req.getId());
            type = channel.getType();
            // Stored config is encrypted; it must go through deserializeConfig before delivery - never send the enc1: prefix out
            config = channelManager.deserializeConfig(channel.getConfig());
        } else {
            type = req.getType();
            if (type == null || type.isBlank()) {
                throw new IllegalArgumentException("Test send requires a channel ID or channel type");
            }
            // In-progress params are not persisted and are used as plain text; values fetched from the list may be masked placeholders and must be rejected
            config = channelManager.inlineTestConfig(req.getConfig());
        }
        try {
            notifyService.sendTest(type, config, req.getTemplate());
            return Result.success(null);
        } catch (IllegalArgumentException e) {
            return Result.fail(e.getMessage());
        } catch (Exception e) {
            log.warn("Notification test send failed channel={}", type, e);
            return Result.fail("Failed to send test message: " + e.getMessage());
        }
    }
}
