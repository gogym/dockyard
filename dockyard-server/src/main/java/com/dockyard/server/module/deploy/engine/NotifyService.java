package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.module.deploy.notify.NotifyChannel;
import com.dockyard.server.module.deploy.notify.NotifyChannelFactory;
import com.dockyard.server.module.deploy.service.NotifyChannelManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.domain.entity.DeployNotifyChannel;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

/**
 * Deploy notification service: DingTalk/WeCom/Feishu/Slack/email/generic webhook channels + custom
 * template variable rendering.
 * <p>
 * Deploy success/failure notifications are delivered via the global channels selected by a service
 * (per-channel template rendering, no send when none selected); patrol failures and threshold alerts
 * go uniformly through {@link #sendAlertAsync(String)}, pushed to enabled channels with receive_alert=1.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class NotifyService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Pending-notification queue cap: when full, the downstream IM/SMTP is stuck; dropping with a warning is safer than unbounded buildup */
    private static final int QUEUE_CAPACITY = 200;

    private final DeployServiceRepository serviceRepository;
    private final NotifyChannelFactory channelFactory;
    private final NotifyChannelManager channelManager;

    /**
     * Notification delivery pool: must not use CompletableFuture's default ForkJoinPool.commonPool —
     * it is sized by CPU cores and shared JVM-wide, while notifications are blocking HTTP/SMTP IO
     * (a slow downstream hangs for tens of seconds), which would fill the common pool and also slow
     * parallel streams and other async tasks
     */
    private ThreadPoolExecutor notifyExecutor;

    @PostConstruct
    public void init() {
        notifyExecutor = new ThreadPoolExecutor(2, 2, 0L, TimeUnit.MILLISECONDS,
                new ArrayBlockingQueue<>(QUEUE_CAPACITY), r -> {
                    Thread thread = new Thread(r, "deploy-notify");
                    thread.setDaemon(true);
                    return thread;
                });
    }

    @PreDestroy
    public void shutdown() {
        notifyExecutor.shutdown();
        try {
            if (!notifyExecutor.awaitTermination(5, TimeUnit.SECONDS)) {
                notifyExecutor.shutdownNow();
            }
        } catch (InterruptedException e) {
            notifyExecutor.shutdownNow();
            Thread.currentThread().interrupt();
        }
    }

    /**
     * Async notification after task failure (never blocks engine threads; returns immediately when
     * the service has no notification target)
     */
    public void onTaskFailedAsync(DeployTask task, String errorMsg) {
        submit("Failure notify taskId=" + task.getId(), () -> onTaskFailed(task, errorMsg));
    }

    /**
     * Async notification after task success (sent only when the service enables success notifications
     * and has a notification target)
     */
    public void onTaskSuccessAsync(DeployTask task) {
        submit("Success notify taskId=" + task.getId(), () -> onTaskSuccess(task));
    }

    /**
     * Submits to the notification pool; a full queue raises RejectedExecutionException, converted into
     * a drop-with-warning (the task context already swallows exceptions one level down; here we only
     * ensure the caller is never affected)
     */
    private void submit(String what, Runnable task) {
        try {
            notifyExecutor.execute(task);
        } catch (RejectedExecutionException e) {
            log.warn("{} dropped: the notification queue is full ({} pending); check whether the notification channels are reachable",
                    what, notifyExecutor.getQueue().size());
        }
    }

    /**
     * Sends the failure notification synchronously (exceptions swallowed internally, logging only)
     */
    void onTaskFailed(DeployTask task, String errorMsg) {
        try {
            DeployService service = serviceRepository.selectById(task.getServiceId());
            if (!hasNotifyTarget(service)) {
                return;
            }
            String reason = errorMsg == null ? "Unknown reason" : errorMsg;
            if (reason.length() > 200) {
                reason = reason.substring(0, 200) + "...";
            }
            Map<String, String> vars = buildVars(task, "failed", reason);
            dispatch(service, vars, false, task.getId(), "Failure");
        } catch (Exception e) {
            log.warn("Failed to send the failure notification taskId={}", task.getId(), e);
        }
    }

    /**
     * Sends the success notification synchronously (exceptions swallowed internally, logging only)
     */
    void onTaskSuccess(DeployTask task) {
        try {
            DeployService service = serviceRepository.selectById(task.getServiceId());
            if (service == null || service.getNotifySuccess() == null || service.getNotifySuccess() != 1) {
                return;
            }
            if (!hasNotifyTarget(service)) {
                return;
            }
            Map<String, String> vars = buildVars(task, "success", null);
            dispatch(service, vars, true, task.getId(), "Success");
        } catch (Exception e) {
            log.warn("Failed to send the success notification taskId={}", task.getId(), e);
        }
    }

    /**
     * Sends a test message (the front end's "send test" button; exceptions propagate to the caller
     * as error hints)
     *
     * @param channel  channel type (auto-detected from config.webhook when empty)
     * @param config   channel params (must be decrypted plaintext; mask placeholders are intercepted
     *                 by the caller, otherwise they go out as-is)
     * @param template message template (the default success template when empty)
     */
    public void sendTest(String channel, Map<String, String> config, String template) throws Exception {
        Map<String, String> safeConfig = config == null ? new HashMap<>() : new HashMap<>(config);
        NotifyChannel notifyChannel = resolveChannel(channel, safeConfig);
        Map<String, String> vars = testVars();
        String text = render(template, vars, true);
        notifyChannel.send(safeConfig, text);
    }

    /**
     * Async alert push (uniform entry for patrol failures/threshold alerts): pushed to enabled channels
     * with receive_alert=1
     *
     * @return whether a deliverable alert channel exists (callers use it to mark alert records as "notified")
     */
    public boolean sendAlertAsync(String message) {
        List<DeployNotifyChannel> channels = channelManager.alertChannels();
        if (channels.isEmpty()) {
            return false;
        }
        String text = "[DockYard Alert] " + message + "\nTime: " + LocalDateTime.now().format(FORMATTER);
        submit("Alert push", () -> {
            for (DeployNotifyChannel channel : channels) {
                try {
                    // Stored secret keys are ciphertext; decrypt via deserializeConfig before delivery
                    channelFactory.get(channel.getType())
                            .send(channelManager.deserializeConfig(channel.getConfig()), text);
                } catch (Exception e) {
                    log.warn("Alert push failed channel={}", channel.getName(), e);
                }
            }
        });
        return true;
    }

    /**
     * Whether a notification target exists (selected global channels)
     */
    private boolean hasNotifyTarget(DeployService service) {
        return service != null
                && service.getNotifyChannelIds() != null
                && !service.getNotifyChannelIds().isBlank();
    }

    /**
     * Delivers via the global channels selected by the service (per-channel template rendering, one
     * channel's failure never affects others); when none selected or all disabled, log only, no send
     */
    private void dispatch(DeployService service, Map<String, String> vars, boolean success, Long taskId, String label) {
        List<DeployNotifyChannel> channels = channelManager.resolveEnabled(
                channelManager.parseChannelIds(service.getNotifyChannelIds()));
        if (channels.isEmpty()) {
            log.warn("{} not delivered: the service has no enabled notification channels selected taskId={}", label, taskId);
            return;
        }
        for (DeployNotifyChannel channel : channels) {
            try {
                String text = render(channel.getTemplate(), vars, success);
                // As above: secret keys in channel params are stored encrypted, decrypt before delivery
                channelFactory.get(channel.getType())
                        .send(channelManager.deserializeConfig(channel.getConfig()), text);
                log.info("{} delivered taskId={} channel={}", label, taskId, channel.getName());
            } catch (Exception e) {
                log.warn("{} delivery failed taskId={} channel={}", label, taskId, channel.getName(), e);
            }
        }
    }

    /**
     * Resolves a channel: explicit type first; otherwise auto-detected from the webhook URL
     */
    private NotifyChannel resolveChannel(String channel, Map<String, String> config) {
        if (channel != null && !channel.isBlank()) {
            return channelFactory.get(channel.trim());
        }
        return channelFactory.detectByWebhook(config == null ? null : config.get("webhook"));
    }

    /**
     * Builds template variables (task context)
     */
    private Map<String, String> buildVars(DeployTask task, String statusLabel, String error) {
        Map<String, String> vars = new HashMap<>();
        vars.put("serviceName", safe(task.getServiceName()));
        vars.put("serverName", safe(task.getServerName()));
        vars.put("taskId", task.getId() == null ? "-" : String.valueOf(task.getId()));
        vars.put("tag", safe(task.getDeployTag()));
        vars.put("profile", safe(task.getProfile()));
        vars.put("action", safe(task.getAction()));
        vars.put("triggerBy", safe(task.getTriggerBy()));
        vars.put("triggerType", safe(task.getTriggerType()));
        vars.put("status", statusLabel);
        long costSeconds = task.getCostMs() == null ? 0 : task.getCostMs() / 1000;
        vars.put("cost", task.getCostMs() == null ? "-" : costSeconds + "s");
        vars.put("error", error == null ? "-" : error);
        vars.put("time", LocalDateTime.now().format(FORMATTER));
        return vars;
    }

    /**
     * Test message variables
     */
    private Map<String, String> testVars() {
        Map<String, String> vars = new HashMap<>();
        vars.put("serviceName", "Sample service");
        vars.put("serverName", "Sample server");
        vars.put("taskId", "0");
        vars.put("tag", "test");
        vars.put("profile", "-");
        vars.put("action", "deploy");
        vars.put("triggerBy", "system");
        vars.put("triggerType", "manual");
        vars.put("status", "success");
        vars.put("cost", "0s");
        vars.put("error", "-");
        vars.put("time", LocalDateTime.now().format(FORMATTER));
        return vars;
    }

    /**
     * Renders a message: the default format when the template is empty; otherwise ${var} replacement
     */
    String render(String template, Map<String, String> vars, boolean success) {
        if (template == null || template.isBlank()) {
            return defaultText(vars, success);
        }
        String text = template;
        for (Map.Entry<String, String> entry : vars.entrySet()) {
            text = text.replace("${" + entry.getKey() + "}", entry.getValue());
        }
        return text;
    }

    private String defaultText(Map<String, String> vars, boolean success) {
        StringBuilder sb = new StringBuilder();
        sb.append("[DockYard Deploy] Service ").append(vars.get("serviceName"))
                .append(" deploy ").append(vars.get("status")).append("\n")
                .append("Task #").append(vars.get("taskId")).append("\n")
                .append("Tag: ").append(vars.get("tag")).append("\n")
                .append("Triggered by: ").append(vars.get("triggerBy")).append("\n");
        if (success) {
            sb.append("Duration: ").append(vars.get("cost")).append("\n");
        } else {
            sb.append("Reason: ").append(vars.get("error")).append("\n");
        }
        sb.append("Time: ").append(vars.get("time"));
        return sb.toString();
    }

    private String safe(String value) {
        return value == null || value.isBlank() ? "-" : value;
    }
}
