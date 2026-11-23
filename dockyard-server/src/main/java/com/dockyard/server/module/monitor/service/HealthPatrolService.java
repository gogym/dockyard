package com.dockyard.server.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.module.deploy.engine.NotifyService;
import com.dockyard.server.module.monitor.repository.DeployAlertLogRepository;
import com.dockyard.server.module.monitor.repository.DeployHealthPatrolRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.ssh.LocalCommandRunner;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployAlertLog;
import com.dockyard.server.domain.entity.DeployHealthPatrol;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.PatrolQueryReq;
import com.dockyard.server.domain.dto.resp.PatrolResp;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import com.dockyard.server.common.TaskStatus;

/**
 * Service health patrol: scheduled/manual probing of enabled services' health-check URLs, results
 * persisted and failure notifications pushed.
 * <p>
 * Reuses {@link SshCommandRunner} to run curl on the target server itself (same command shape as the
 * service health-check step); scheduled patrols run only when {@code dockyard.jenkins.patrol-enabled=true},
 * manual triggers ignore the switch. History is purged with the monitoring retention window.
 * Failure alerts go to all enabled global notification channels with receive_alert=1
 * (via {@link NotifyService#sendAlertAsync}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class HealthPatrolService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final int DEFAULT_LIST_LIMIT = 100;
    private static final int MAX_LIST_LIMIT = 500;
    private static final int CURL_TIMEOUT_SECONDS = 5;
    /** Cooldown (minutes) for writing a patrol failure into the alert center; the same service is not re-recorded within the window */
    private static final int PATROL_ALERT_COOLDOWN_MINUTES = 30;
    /** Max alert message length (matches AlertRuleService's cap) */
    private static final int MAX_ALERT_MESSAGE_LENGTH = 500;

    private final JenkinsProperties properties;
    private final DeployServiceRepository serviceRepository;
    private final DeployServerRepository serverRepository;
    private final DeployServerManager serverManager;
    private final SshExecutor sshExecutor;
    private final DeployHealthPatrolRepository patrolRepository;
    private final DeployAlertLogRepository alertLogRepository;
    private final NotifyService notifyService;

    private ThreadPoolTaskScheduler scheduler;

    @PostConstruct
    public void init() {
        if (!properties.isPatrolEnabled()) {
            log.info("Service health patrol disabled (dockyard.jenkins.patrol-enabled=false)");
            return;
        }
        scheduler = new ThreadPoolTaskScheduler();
        scheduler.setPoolSize(1);
        scheduler.setThreadNamePrefix("health-patrol-");
        scheduler.setDaemon(true);
        scheduler.initialize();
        long interval = Math.max(properties.getPatrolIntervalSeconds(), 60);
        scheduler.scheduleWithFixedDelay(this::patrolAll, Duration.ofSeconds(interval));
        log.info("Service health patrol enabled, interval {} s", interval);
    }

    @PreDestroy
    public void destroy() {
        if (scheduler != null) {
            scheduler.shutdown();
        }
    }

    /**
     * Patrols all enabled services (shared by scheduled and manual runs; one service's failure does not
     * affect the others)
     */
    public int patrolAll() {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployService::getStatus, 1);
        List<DeployService> services = serviceRepository.selectList(wrapper);
        int checked = 0;
        for (DeployService service : services) {
            try {
                if (patrolOne(service) != null) {
                    checked++;
                }
            } catch (Exception e) {
                log.warn("Service patrol failed service={} ", service.getName(), e);
            }
        }
        log.info("Health patrol finished, {} service(s) checked", checked);
        return checked;
    }

    /**
     * Patrols a single service and returns the result (a skipped record is returned when server/URL is
     * unconfigured)
     */
    public PatrolResp patrolOne(DeployService service) {
        String url = service.getHealthCheckUrl();
        Long serverId = service.getDefaultServerId();
        LocalDateTime now = LocalDateTime.now();

        DeployHealthPatrol record = new DeployHealthPatrol();
        record.setServiceId(service.getId());
        record.setServiceName(service.getName());
        record.setServerId(serverId);
        record.setCheckedAt(now);
        record.setCreatedAt(now);

        if (url == null || url.isBlank()) {
            save(record, TaskStatus.SKIPPED, "Service has no health-check URL configured", null);
        } else if (url.contains("${")) {
            // The URL contains pipeline variables (e.g. ${tag}) that cannot resolve outside a deploy context; skipped
            save(record, TaskStatus.SKIPPED, "Health-check URL contains pipeline variables and cannot be patrolled on a schedule", null);
        } else if (serverId == null) {
            save(record, TaskStatus.SKIPPED, "Service has no default deploy server configured", null);
        } else {
            checkRemote(record, serverId, url.trim());
        }
        return toResp(record);
    }

    /**
     * Patrol result list (newest first)
     */
    public List<PatrolResp> list(PatrolQueryReq req) {
        LambdaQueryWrapper<DeployHealthPatrol> wrapper = new LambdaQueryWrapper<>();
        if (req != null && req.getServiceId() != null && req.getServiceId() > 0) {
            wrapper.eq(DeployHealthPatrol::getServiceId, req.getServiceId());
        }
        wrapper.orderByDesc(DeployHealthPatrol::getCheckedAt);
        int limit = req == null || req.getLimit() == null ? DEFAULT_LIST_LIMIT
                : Math.min(Math.max(req.getLimit(), 1), MAX_LIST_LIMIT);
        Page<DeployHealthPatrol> page = new Page<>(1, limit);
        page.setSearchCount(false);
        List<PatrolResp> list = new ArrayList<>();
        for (DeployHealthPatrol record : patrolRepository.selectPage(page, wrapper).getRecords()) {
            list.add(toResp(record));
        }
        return list;
    }

    /**
     * Purges patrol results older than the given time (called by the retention policy)
     */
    public int purgeBefore(LocalDateTime time) {
        LambdaQueryWrapper<DeployHealthPatrol> wrapper = new LambdaQueryWrapper<>();
        wrapper.lt(DeployHealthPatrol::getCheckedAt, time);
        return patrolRepository.delete(wrapper);
    }

    // ---------------- Internal ----------------

    /**
     * Detects the remote target's OS via uname: Linux returns /dev/null;
     * Windows targets (no uname under the default cmd/powershell shell) return NUL
     */
    private String remoteDevNull(SshCommandRunner runner) {
        List<String> lines = new ArrayList<>();
        try {
            runner.run("uname -s", lines::add);
        } catch (Exception e) {
            return "NUL";
        }
        return lines.stream().anyMatch(l -> l != null && l.trim().startsWith("Linux"))
                ? "/dev/null" : "NUL";
    }

    /**
     * Runs a single curl probe on the target server itself (same command shape as the service health check)
     */
    private void checkRemote(DeployHealthPatrol record, Long serverId, String url) {
        DeployServer server = serverRepository.selectById(serverId);
        if (server == null) {
            save(record, TaskStatus.SKIPPED, "Deploy server not found: " + serverId, null);
            return;
        }
        record.setServerName(server.getName());
        long begin = System.currentTimeMillis();
        try {
            int exit;
            if (serverManager.isLocal(serverId)) {
                // Target is the platform host: no SSH, curl runs directly on the platform host (null device
                // adapted to the local shell's semantics)
                String probeCommand = "curl -f -s -o " + LocalShell.devNull()
                        + " -m " + CURL_TIMEOUT_SECONDS + " " + url;
                exit = new LocalCommandRunner().run(probeCommand, line -> { });
            } else {
                DeployServerManager.ServerWithCredential swc = serverManager.loadWithCredential(serverId);
                try (SshCommandRunner runner = new SshCommandRunner(sshExecutor, server, swc.plainCredential(), null)) {
                    // Null device adapted to the target OS: Windows (cmd/powershell) has no /dev/null and needs NUL
                    String probeCommand = "curl -f -s -o " + remoteDevNull(runner)
                            + " -m " + CURL_TIMEOUT_SECONDS + " " + url;
                    exit = runner.run(probeCommand, line -> { });
                }
            }
            long cost = System.currentTimeMillis() - begin;
            record.setCostMs(cost);
            if (exit == 0) {
                save(record, "healthy", null, cost);
            } else {
                save(record, "unhealthy", "curl exit code " + exit + " (5 s timeout / connection failure / HTTP non-2xx)", cost);
            }
        } catch (Exception e) {
            long cost = System.currentTimeMillis() - begin;
            record.setCostMs(cost);
            String reason = "Probe error: " + e.getMessage();
            if (reason.length() > 480) {
                reason = reason.substring(0, 480);
            }
            save(record, "unhealthy", reason, cost);
        }
    }

    private void save(DeployHealthPatrol record, String status, String message, Long costMs) {
        record.setStatus(status);
        record.setMessage(message);
        record.setCostMs(costMs);
        try {
            patrolRepository.insert(record);
        } catch (Exception e) {
            log.warn("Failed to persist the patrol result service={}", record.getServiceName(), e);
        }
        if ("unhealthy".equals(status)) {
            log.warn("Health patrol found an unhealthy service: {} ({})", record.getServiceName(), message);
            recordPatrolAlert(record);
        }
    }

    /**
     * Links a patrol failure into the alert center: writes a system alert record (ruleId=0, metric=patrol),
     * deduped per service within the cooldown; after writing, pushes to the global alert channels
     * (record-only when no channel exists)
     */
    private void recordPatrolAlert(DeployHealthPatrol record) {
        try {
            LocalDateTime now = LocalDateTime.now();
            LambdaQueryWrapper<DeployAlertLog> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(DeployAlertLog::getMetric, "patrol")
                    .eq(DeployAlertLog::getServerId, record.getServerId())
                    .like(DeployAlertLog::getMessage, "Service [" + record.getServiceName() + "]")
                    .ge(DeployAlertLog::getCreatedAt, now.minusMinutes(PATROL_ALERT_COOLDOWN_MINUTES))
                    .last("LIMIT 1");
            if (alertLogRepository.selectCount(wrapper) > 0) {
                return;
            }
            String message = "Health patrol failed for service [" + record.getServiceName() + "] ("
                    + record.getServerName() + "): " + (record.getMessage() == null ? "-" : record.getMessage());
            DeployAlertLog alert = new DeployAlertLog();
            alert.setRuleId(0L);
            alert.setServerId(record.getServerId());
            alert.setServerName(record.getServerName());
            alert.setMetric("patrol");
            alert.setMessage(message.length() > MAX_ALERT_MESSAGE_LENGTH
                    ? message.substring(0, MAX_ALERT_MESSAGE_LENGTH) : message);
            alert.setNotified(0);
            alert.setCreatedAt(now);
            alertLogRepository.insert(alert);
            // Push to the global alert channels; the notified flag is written back on successful delivery
            if (notifyService.sendAlertAsync(alert.getMessage())) {
                DeployAlertLog update = new DeployAlertLog();
                update.setId(alert.getId());
                update.setNotified(1);
                alertLogRepository.updateById(update);
            }
        } catch (Exception e) {
            log.warn("Failed to write the patrol alert record service={}", record.getServiceName(), e);
        }
    }

    private PatrolResp toResp(DeployHealthPatrol record) {
        return PatrolResp.builder()
                .id(record.getId())
                .serviceId(record.getServiceId())
                .serviceName(record.getServiceName())
                .serverId(record.getServerId())
                .serverName(record.getServerName())
                .status(record.getStatus())
                .message(record.getMessage())
                .costMs(record.getCostMs())
                .checkedAt(record.getCheckedAt() == null ? null : record.getCheckedAt().format(FORMATTER))
                .build();
    }
}
