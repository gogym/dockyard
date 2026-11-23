package com.dockyard.server.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.domain.entity.DeployServer;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Scheduled resource metric collector
 * <p>
 * Enabled only when {@code dockyard.jenkins.monitor-enabled=true}; periodically iterates enabled
 * servers to collect resource metrics and purges history beyond the retention days to avoid
 * unbounded growth.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class MetricCollector {

    private final JenkinsProperties properties;
    private final DeployServerRepository serverRepository;
    private final ResourceMonitorService resourceMonitorService;
    private final AlertRuleService alertRuleService;
    private final HealthPatrolService healthPatrolService;

    private ThreadPoolTaskScheduler scheduler;

    @PostConstruct
    public void init() {
        if (!properties.isMonitorEnabled()) {
            log.info("Scheduled resource collection disabled (dockyard.jenkins.monitor-enabled=false)");
            return;
        }
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("metric-collector-");
        scheduler.setDaemon(true);
        scheduler.initialize();

        long interval = Math.max(properties.getMonitorIntervalSeconds(), 10);
        scheduler.scheduleWithFixedDelay(this::collectAll, Duration.ofSeconds(interval));
        // Purge expired history once a day
        scheduler.scheduleWithFixedDelay(this::purge, Duration.ofHours(24));
        log.info("Scheduled resource collection enabled, interval {}s, retention {} days",
                interval, properties.getMonitorRetentionDays());
    }

    @PreDestroy
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    private void collectAll() {
        try {
            LambdaQueryWrapper<DeployServer> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(DeployServer::getStatus, 1);
            List<DeployServer> servers = serverRepository.selectList(wrapper);
            for (DeployServer server : servers) {
                resourceMonitorService.collectAndSave(server);
            }
        } catch (Exception e) {
            log.error("Resource collection batch failed", e);
        }
    }

    private void purge() {
        try {
            int days = Math.max(properties.getMonitorRetentionDays(), 1);
            int removed = resourceMonitorService.purgeBefore(LocalDateTime.now().minusDays(days));
            if (removed > 0) {
                log.info("Purged {} expired resource metrics (retention {} days)", removed, days);
            }
            // Alert logs are purged under the same retention policy
            int removedAlerts = alertRuleService.purgeLogsBefore(LocalDateTime.now().minusDays(days));
            if (removedAlerts > 0) {
                log.info("Purged {} expired alert records (retention {} days)", removedAlerts, days);
            }
            // Patrol results are purged under the same retention policy
            int removedPatrols = healthPatrolService.purgeBefore(LocalDateTime.now().minusDays(days));
            if (removedPatrols > 0) {
                log.info("Purged {} expired patrol results (retention {} days)", removedPatrols, days);
            }
        } catch (Exception e) {
            log.error("Resource metric history purge failed", e);
        }
    }
}
