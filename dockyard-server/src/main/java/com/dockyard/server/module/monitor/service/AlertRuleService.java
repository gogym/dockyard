package com.dockyard.server.module.monitor.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dockyard.server.module.deploy.engine.NotifyService;
import com.dockyard.server.module.monitor.repository.DeployAlertLogRepository;
import com.dockyard.server.module.monitor.repository.DeployAlertRuleRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.domain.entity.DeployAlertLog;
import com.dockyard.server.domain.entity.DeployAlertRule;
import com.dockyard.server.domain.entity.DeployMetric;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.dto.req.AlertLogQueryReq;
import com.dockyard.server.domain.dto.req.AlertRuleSaveReq;
import com.dockyard.server.domain.dto.resp.AlertLogResp;
import com.dockyard.server.domain.dto.resp.AlertRuleResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Monitoring threshold alert service: rule CRUD + sampling evaluation + cooldown dedup + alert channel push
 * <p>
 * The evaluation entry point is {@link #evaluate(DeployMetric)}, called by {@code ResourceMonitorService} after
 * each sample is persisted; a rule does not alert again while inside its cooldown window.
 * Notifications are pushed to the enabled global channels with receive_alert=1 ({@link NotifyService#sendAlertAsync}).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AlertRuleService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private static final Set<String> METRICS = Set.of("cpu", "mem", "disk", "load");
    private static final Set<String> COMPARATORS = Set.of("gt", "lt");

    private static final int DEFAULT_LOG_LIMIT = 100;
    private static final int MAX_LOG_LIMIT = 500;
    private static final int DEFAULT_COOLDOWN_MINUTES = 30;
    private static final int MAX_MESSAGE_LENGTH = 500;

    private final DeployAlertRuleRepository ruleRepository;
    private final DeployAlertLogRepository logRepository;
    private final DeployServerRepository serverRepository;
    private final NotifyService notifyService;

    // ---------------- Rule CRUD ----------------

    /**
     * Rule list (with server names)
     */
    public List<AlertRuleResp> listRules() {
        List<DeployAlertRule> rules = ruleRepository.selectList(new LambdaQueryWrapper<>());
        List<AlertRuleResp> list = new ArrayList<>(rules.size());
        for (DeployAlertRule rule : rules) {
            list.add(toRuleResp(rule));
        }
        return list;
    }

    /**
     * Saves a rule (create/update); validates metric/comparator/threshold range
     */
    public AlertRuleResp saveRule(AlertRuleSaveReq req) {
        String metric = req.getMetric() == null ? "" : req.getMetric().trim().toLowerCase();
        String comparator = req.getComparator() == null ? "" : req.getComparator().trim().toLowerCase();
        if (!METRICS.contains(metric)) {
            throw new IllegalArgumentException("Metric must be one of cpu/mem/disk/load");
        }
        if (!COMPARATORS.contains(comparator)) {
            throw new IllegalArgumentException("Comparator must be gt or lt");
        }
        Double threshold = req.getThreshold();
        if (threshold == null || threshold < 0 || threshold > 100) {
            throw new IllegalArgumentException("Threshold must be between 0 and 100");
        }

        DeployAlertRule rule = req.getId() == null ? new DeployAlertRule() : ruleRepository.selectById(req.getId());
        if (rule == null) {
            throw new IllegalArgumentException("Alert rule not found or already deleted");
        }
        rule.setServerId(req.getServerId() == null || req.getServerId() < 0 ? 0L : req.getServerId());
        rule.setMetric(metric);
        rule.setComparator(comparator);
        rule.setThreshold(threshold);
        rule.setCooldownMinutes(req.getCooldownMinutes() == null || req.getCooldownMinutes() < 1
                ? DEFAULT_COOLDOWN_MINUTES : req.getCooldownMinutes());
        rule.setEnabled(req.getEnabled() != null && req.getEnabled() == 1 ? 1 : 0);
        // Notifications are pushed to the global alert channels (enabled channels with receive_alert=1); rules no longer carry per-rule notification config
        LocalDateTime now = LocalDateTime.now();
        if (rule.getCreatedAt() == null) {
            rule.setCreatedAt(now);
        }
        rule.setUpdatedAt(now);
        if (rule.getId() == null) {
            ruleRepository.insert(rule);
        } else {
            ruleRepository.updateById(rule);
        }
        return toRuleResp(rule);
    }

    /**
     * Deletes a rule
     */
    public void deleteRule(Long id) {
        ruleRepository.deleteById(id);
    }

    /**
     * Alert log list (newest first)
     */
    public List<AlertLogResp> listLogs(AlertLogQueryReq req) {
        LambdaQueryWrapper<DeployAlertLog> wrapper = new LambdaQueryWrapper<>();
        if (req != null && req.getServerId() != null && req.getServerId() > 0) {
            wrapper.eq(DeployAlertLog::getServerId, req.getServerId());
        }
        wrapper.orderByDesc(DeployAlertLog::getCreatedAt);
        int limit = req == null || req.getLimit() == null ? DEFAULT_LOG_LIMIT
                : Math.min(Math.max(req.getLimit(), 1), MAX_LOG_LIMIT);
        com.baomidou.mybatisplus.extension.plugins.pagination.Page<DeployAlertLog> page =
                new com.baomidou.mybatisplus.extension.plugins.pagination.Page<>(1, limit);
        page.setSearchCount(false);
        List<DeployAlertLog> records = logRepository.selectPage(page, wrapper).getRecords();
        List<AlertLogResp> list = new ArrayList<>(records.size());
        for (DeployAlertLog logItem : records) {
            list.add(toLogResp(logItem));
        }
        return list;
    }

    /**
     * Purges alert logs before the given time (invoked by the retention policy)
     */
    public int purgeLogsBefore(LocalDateTime time) {
        LambdaQueryWrapper<DeployAlertLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.lt(DeployAlertLog::getCreatedAt, time);
        return logRepository.delete(wrapper);
    }

    // ---------------- Alert evaluation ----------------

    /**
     * Sample evaluation: on an enabled rule hit past its cooldown window, records the alert and pushes the
     * notification asynchronously (swallows exceptions internally so sampling is never affected)
     */
    public void evaluate(DeployMetric metric) {
        if (metric == null || metric.getServerId() == null) {
            return;
        }
        try {
            LambdaQueryWrapper<DeployAlertRule> wrapper = new LambdaQueryWrapper<>();
            wrapper.eq(DeployAlertRule::getEnabled, 1)
                    .and(w -> w.eq(DeployAlertRule::getServerId, 0L)
                            .or().eq(DeployAlertRule::getServerId, metric.getServerId()));
            List<DeployAlertRule> rules = ruleRepository.selectList(wrapper);
            if (rules.isEmpty()) {
                return;
            }
            String serverName = resolveServerName(metric.getServerId());
            LocalDateTime now = LocalDateTime.now();
            for (DeployAlertRule rule : rules) {
                Double value = extractValue(metric, rule.getMetric());
                if (value == null || !isTriggered(rule, value) || inCooldown(rule, now)) {
                    continue;
                }
                fireAlert(rule, metric.getServerId(), serverName, value, now);
            }
        } catch (Exception e) {
            log.warn("Alert evaluation failed, serverId={}", metric.getServerId(), e);
        }
    }

    private Double extractValue(DeployMetric metric, String metricKey) {
        return switch (metricKey) {
            case "cpu" -> metric.getCpuPercent();
            case "mem" -> metric.getMemPercent();
            case "disk" -> metric.getDiskPercent();
            case "load" -> metric.getLoadAvg();
            default -> null;
        };
    }

    private boolean isTriggered(DeployAlertRule rule, double value) {
        return "lt".equals(rule.getComparator()) ? value < rule.getThreshold() : value > rule.getThreshold();
    }

    /**
     * Cooldown check: skips when the rule's most recent alert is still inside the cooldown window
     */
    private boolean inCooldown(DeployAlertRule rule, LocalDateTime now) {
        int cooldown = rule.getCooldownMinutes() == null || rule.getCooldownMinutes() < 1
                ? DEFAULT_COOLDOWN_MINUTES : rule.getCooldownMinutes();
        LambdaQueryWrapper<DeployAlertLog> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(DeployAlertLog::getRuleId, rule.getId())
                .ge(DeployAlertLog::getCreatedAt, now.minusMinutes(cooldown))
                .orderByDesc(DeployAlertLog::getCreatedAt)
                .last("LIMIT 1");
        return logRepository.selectCount(wrapper) > 0;
    }

    private void fireAlert(DeployAlertRule rule, Long serverId, String serverName, double value, LocalDateTime now) {
        String metricLabel = metricLabel(rule.getMetric());
        String comparatorLabel = "lt".equals(rule.getComparator()) ? "below" : "above";
        // Load is an absolute value (not a percentage), so its message is formatted separately
        String message = "load".equals(rule.getMetric())
                ? String.format("Server [%s] 1-min load %.2f %s threshold %.2f",
                        serverName, value, comparatorLabel, rule.getThreshold())
                : String.format("Server [%s] %s %.1f%% %s threshold %.1f%%",
                        serverName, metricLabel, value, comparatorLabel, rule.getThreshold());
        if (message.length() > MAX_MESSAGE_LENGTH) {
            message = message.substring(0, MAX_MESSAGE_LENGTH);
        }

        DeployAlertLog logItem = new DeployAlertLog();
        logItem.setRuleId(rule.getId());
        logItem.setServerId(serverId);
        logItem.setServerName(serverName);
        logItem.setMetric(rule.getMetric());
        logItem.setComparator(rule.getComparator());
        logItem.setThreshold(rule.getThreshold());
        logItem.setActualValue(value);
        logItem.setMessage(message);
        logItem.setNotified(0);
        logItem.setCreatedAt(now);
        logRepository.insert(logItem);

        boolean notified = notifyService.sendAlertAsync(message);
        if (notified) {
            DeployAlertLog update = new DeployAlertLog();
            update.setId(logItem.getId());
            update.setNotified(1);
            logRepository.updateById(update);
        }
        log.info("Alert recorded: {}", message);
    }

    // ---------------- Helpers ----------------

    private AlertRuleResp toRuleResp(DeployAlertRule rule) {
        return AlertRuleResp.builder()
                .id(rule.getId())
                .serverId(rule.getServerId())
                .serverName(rule.getServerId() == null || rule.getServerId() == 0 ? null
                        : resolveServerName(rule.getServerId()))
                .metric(rule.getMetric())
                .comparator(rule.getComparator())
                .threshold(rule.getThreshold())
                .cooldownMinutes(rule.getCooldownMinutes())
                .enabled(rule.getEnabled())
                .build();
    }

    private AlertLogResp toLogResp(DeployAlertLog logItem) {
        return AlertLogResp.builder()
                .id(logItem.getId())
                .ruleId(logItem.getRuleId())
                .serverId(logItem.getServerId())
                .serverName(logItem.getServerName())
                .metric(logItem.getMetric())
                .comparator(logItem.getComparator())
                .threshold(logItem.getThreshold())
                .actualValue(logItem.getActualValue())
                .message(logItem.getMessage())
                .notified(logItem.getNotified())
                .createdAt(logItem.getCreatedAt() == null ? null : logItem.getCreatedAt().format(FORMATTER))
                .build();
    }

    private String resolveServerName(Long serverId) {
        if (serverId == null) {
            return "-";
        }
        DeployServer server = serverRepository.selectById(serverId);
        return server == null || server.getName() == null ? "-" : server.getName();
    }

    private String metricLabel(String metric) {
        return switch (metric) {
            case "cpu" -> "CPU usage";
            case "mem" -> "Memory usage";
            case "disk" -> "Disk usage";
            case "load" -> "1-min load";
            default -> metric;
        };
    }

}
