package com.dockyard.server.module.webhook.controller;

import com.dockyard.server.common.result.Result;
import com.dockyard.server.common.auth.Anonymous;
import com.dockyard.server.module.webhook.service.WebhookPayloadParser;
import com.dockyard.server.module.webhook.service.WebhookTriggerService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

/**
 * Git webhook receiving endpoint (no login auth; the random token in the URL locates the service)
 * <p>
 * Supports push and tag events of GitHub / Gitea / GitLab
 */
@Slf4j
@Tag(name = "Git Webhook Trigger")
@RestController
@RequiredArgsConstructor
public class WebhookController {

    private final WebhookTriggerService triggerService;

    @Operation(summary = "Webhook-triggered deploy (POST /api/webhook/{token})")
    @Anonymous
    @PostMapping("/api/webhook/{token}")
    public Result<String> webhook(@PathVariable("token") String token,
                                  @RequestBody(required = false) String payload,
                                  HttpServletRequest request) {
        // Event-type headers compatible with the three platforms (GitHub/Gitea use X-GitHub-Event, GitLab uses X-Gitlab-Event)
        String event = request.getHeader("X-GitHub-Event");
        if (event == null || event.isBlank()) {
            event = request.getHeader("X-Gitlab-Event");
        }
        if (event == null || event.isBlank()) {
            event = request.getHeader("X-Gogs-Event");
        }
        WebhookPayloadParser.GitPushEvent pushEvent = WebhookPayloadParser.parse(event, payload);
        if (pushEvent == null) {
            // Non-push/tag events are always ignored with 200 to avoid a retry storm on the Git platform side
            return Result.success("event ignored");
        }
        log.info("Received webhook push: ref={} pusher={} deleted={}",
                pushEvent.refName(), pushEvent.pusher(), pushEvent.deleted());
        return Result.success(triggerService.trigger(token, pushEvent));
    }
}
