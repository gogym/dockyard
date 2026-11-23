package com.dockyard.server.module.webhook.service;

import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.module.deploy.service.DeployTaskManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.trigger.service.TriggerMonitorService;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

/**
 * Webhook trigger: token locates the service → branch/tag matching → create an auto deploy task
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class WebhookTriggerService {

    private final DeployServiceRepository serviceRepository;
    private final DeployServerRepository serverRepository;
    private final DeployTaskManager taskManager;
    private final TriggerMonitorService triggerMonitorService;

    /**
     * Handle push/tag events
     *
     * @return result message (always HTTP 200; failure details are inside the message for
     * debugging on the Git platform side)
     */
    public String trigger(String token, WebhookPayloadParser.GitPushEvent event) {
        DeployService service = serviceRepository.findByWebhookToken(token);
        if (service == null) {
            log.warn("Invalid webhook token: {}", token);
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, null, null,
                    event.refName(), TriggerMonitorService.RESULT_FAILED, "invalid token", null, event.pusher());
            return "invalid token";
        }
        String pusher = event.pusher();
        if (service.getWebhookEnabled() == null || service.getWebhookEnabled() != 1) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_SKIPPED, "webhook disabled", null, pusher);
            return "webhook disabled for service [" + service.getName() + "]";
        }
        if (service.getStatus() == null || service.getStatus() != 1) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_SKIPPED, "service disabled", null, pusher);
            return "service [" + service.getName() + "] disabled";
        }
        if (event.deleted()) {
            log.info("Webhook ignores a delete event: service={} ref={}", service.getName(), event.refName());
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_SKIPPED, "deleted event ignored", null, pusher);
            return "deleted event ignored";
        }
        if (!branchMatched(service.getWebhookBranch(), event.refType(), event.refName())) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_SKIPPED, "ref not matched", null, pusher);
            return "ref [" + event.refName() + "] not matched, skip";
        }

        Long serverId = service.getDefaultServerId();
        if (serverId == null) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_FAILED, "no default server", null, pusher);
            return "service [" + service.getName() + "] has no default server";
        }
        DeployServer server = serverRepository.selectById(serverId);
        if (server == null) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_FAILED, "default server not found", null, pusher);
            return "default server not found for service [" + service.getName() + "]";
        }
        if (server.getStatus() == null || server.getStatus() != 1) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_FAILED, "default server disabled", null, pusher);
            return "default server [" + server.getName() + "] disabled";
        }

        // tag events use the tag name as the image tag; branch events use the service default tag
        String deployTag = "tag".equals(event.refType())
                ? CommandValidator.checkedToken(event.refName(), "webhook tag")
                : service.getDefaultTag();

        String triggerBy = pusher == null
                ? event.refName()
                : pusher + "@" + event.refName();
        DeployTask task = taskManager.createAutoTask(
                service, serverId, server.getName(), deployTag, "webhook", triggerBy);
        if (task == null) {
            triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                    event.refName(), TriggerMonitorService.RESULT_SKIPPED, "service already running", null, triggerBy);
            return "service [" + service.getName() + "] already running, skip";
        }
        triggerMonitorService.record(TriggerMonitorService.SOURCE_WEBHOOK, service.getId(), service.getName(),
                event.refName(), TriggerMonitorService.RESULT_SUCCESS, "task #" + task.getId() + " created",
                task.getId(), triggerBy);
        return "task #" + task.getId() + " created for service [" + service.getName() + "]";
    }

    /**
     * Branch matching rule: empty = all; tag events only match exactly when the rule equals
     * the tag name or is empty; `xxx*` prefix wildcard; otherwise exact match
     */
    static boolean branchMatched(String rule, String refType, String refName) {
        if (rule == null || rule.isBlank()) {
            return true;
        }
        String normalized = rule.trim();
        if (normalized.endsWith("*")) {
            return refName.startsWith(normalized.substring(0, normalized.length() - 1));
        }
        return normalized.equals(refName);
    }
}
