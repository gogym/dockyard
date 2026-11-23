package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.module.deploy.service.DeployTaskManager;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.trigger.service.TriggerMonitorService;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ScheduledFuture;

/**
 * Scheduled build scheduler: auto-creates deploy tasks from each service's cron expression (Spring 6-field)
 * <p>
 * DeployServiceManager calls refresh/cancel incrementally when services are saved/enabled/disabled/deleted
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class DeployCronScheduler {

    private final DeployServiceRepository serviceRepository;
    private final DeployServerRepository serverRepository;
    private final DeployTaskManager taskManager;
    private final TriggerMonitorService triggerMonitorService;

    /** serviceId → scheduled future */
    private final Map<Long, ScheduledFuture<?>> scheduled = new ConcurrentHashMap<>();

    private ThreadPoolTaskScheduler scheduler;

    @PostConstruct
    public void init() {
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("deploy-cron-");
        scheduler.setDaemon(true);
        scheduler.initialize();

        int registered = 0;
        for (DeployService service : serviceRepository.findCronEnabled()) {
            if (register(service)) {
                registered++;
            }
        }
        log.info("Scheduled build scheduler initialized ({} services registered)", registered);
    }

    @PreDestroy
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    /**
     * Refreshes the schedule after a service config change (cancelled when disabled or expressionless)
     */
    public void refresh(DeployService service) {
        cancel(service.getId());
        if (register(service)) {
            log.info("Scheduled build refreshed: service={} cron={}", service.getName(), service.getCronExpression());
        }
    }

    /**
     * Cancels a service schedule (on service delete/disable)
     */
    public void cancel(Long serviceId) {
        ScheduledFuture<?> future = scheduled.remove(serviceId);
        if (future != null) {
            future.cancel(false);
            log.info("Scheduled build cancelled: serviceId={}", serviceId);
        }
    }

    /**
     * Registers the scheduled job (only when enabled + valid cron)
     */
    private boolean register(DeployService service) {
        if (service.getCronEnabled() == null || service.getCronEnabled() != 1
                || service.getStatus() == null || service.getStatus() != 1
                || service.getCronExpression() == null || service.getCronExpression().isBlank()) {
            return false;
        }
        if (!CronExpression.isValidExpression(service.getCronExpression().trim())) {
            log.warn("Invalid scheduled-build cron expression, skipping registration: service={} cron={}",
                    service.getName(), service.getCronExpression());
            return false;
        }
        Long serviceId = service.getId();
        ScheduledFuture<?> future = scheduler.schedule(
                () -> trigger(serviceId, "cron"),
                new CronTrigger(service.getCronExpression().trim()));
        scheduled.put(serviceId, future);
        log.info("Scheduled build registered: service={} cron={}", service.getName(), service.getCronExpression());
        return true;
    }

    /**
     * Cron trigger (logs and skips when conditions are unmet; never throws)
     */
    private void trigger(Long serviceId, String triggerBy) {
        try {
            DeployService service = serviceRepository.selectById(serviceId);
            if (service == null
                    || service.getCronEnabled() == null || service.getCronEnabled() != 1
                    || service.getStatus() == null || service.getStatus() != 1) {
                return;
            }
            Long serverId = service.getDefaultServerId();
            if (serverId == null) {
                log.info("Cron trigger skipped: service [{}] has no default deploy server", service.getName());
                triggerMonitorService.record(TriggerMonitorService.SOURCE_CRON, service.getId(), service.getName(),
                        null, TriggerMonitorService.RESULT_FAILED, "no default server", null, triggerBy);
                return;
            }
            DeployServer server = serverRepository.selectById(serverId);
            if (server == null || server.getStatus() == null || server.getStatus() != 1) {
                log.info("Cron trigger skipped: service [{}] default server unavailable", service.getName());
                triggerMonitorService.record(TriggerMonitorService.SOURCE_CRON, service.getId(), service.getName(),
                        null, TriggerMonitorService.RESULT_FAILED, "default server unavailable", null, triggerBy);
                return;
            }
            String deployTag = service.getDefaultTag() == null ? "latest" : service.getDefaultTag();
            DeployTask task = taskManager.createAutoTask(
                    service, serverId, server.getName(), deployTag, "cron", triggerBy);
            if (task == null) {
                triggerMonitorService.record(TriggerMonitorService.SOURCE_CRON, service.getId(), service.getName(),
                        null, TriggerMonitorService.RESULT_SKIPPED, "service already running", null, triggerBy);
            } else {
                triggerMonitorService.record(TriggerMonitorService.SOURCE_CRON, service.getId(), service.getName(),
                        null, TriggerMonitorService.RESULT_SUCCESS, "task #" + task.getId() + " created",
                        task.getId(), triggerBy);
            }
        } catch (Exception e) {
            log.error("Scheduled build trigger failed serviceId={}", serviceId, e);
            triggerMonitorService.record(TriggerMonitorService.SOURCE_CRON, serviceId, null,
                    null, TriggerMonitorService.RESULT_FAILED, "trigger error: " + e.getMessage(), null, triggerBy);
        }
    }

    /**
     * Runs one scheduled build immediately (manual entry; same condition checks as the cron trigger)
     */
    public void triggerNow(Long serviceId) {
        trigger(serviceId, "cron-manual");
    }
}
