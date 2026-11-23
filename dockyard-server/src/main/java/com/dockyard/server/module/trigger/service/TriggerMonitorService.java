package com.dockyard.server.module.trigger.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.PageUtils;
import com.dockyard.server.common.Strings;
import com.dockyard.server.module.deploy.service.DeployTaskManager;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.trigger.repository.DeployTriggerLogRepository;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.entity.DeployTriggerLog;
import com.dockyard.server.domain.dto.req.TriggerFireReq;
import com.dockyard.server.domain.dto.req.TriggerLogPageReq;
import com.dockyard.server.domain.dto.resp.TriggerLogResp;
import com.dockyard.server.domain.dto.resp.TriggerScheduleResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import com.dockyard.server.common.TaskStatus;

/**
 * Trigger monitor hub: records webhook/cron/manual trigger logs and provides history queries, next fire times, and manual triggering.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TriggerMonitorService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** message column width (VARCHAR(500)), kept in sync with the schema script */
    private static final int MESSAGE_MAX = 500;

    public static final String RESULT_SUCCESS = TaskStatus.SUCCESS;
    public static final String RESULT_SKIPPED = TaskStatus.SKIPPED;
    public static final String RESULT_FAILED = TaskStatus.FAILED;

    public static final String SOURCE_WEBHOOK = "webhook";
    public static final String SOURCE_CRON = "cron";
    public static final String SOURCE_MANUAL = "manual";

    private final DeployTriggerLogRepository triggerLogRepository;
    private final DeployServiceRepository serviceRepository;
    private final DeployServerRepository serverRepository;
    private final DeployTaskManager taskManager;

    /**
     * Records one trigger log entry (called from webhook/cron/manual flows; failures are logged only and never break the main flow)
     */
    public void record(String source, Long serviceId, String serviceName, String branch,
                       String result, String message, Long taskId, String triggerBy) {
        try {
            DeployTriggerLog entity = new DeployTriggerLog();
            entity.setSource(source);
            entity.setServiceId(serviceId);
            entity.setServiceName(serviceName);
            entity.setBranch(branch);
            entity.setResult(result);
            entity.setMessage(Strings.truncate(message, MESSAGE_MAX));
            entity.setTaskId(taskId);
            entity.setTriggerBy(triggerBy);
            entity.setCreatedAt(LocalDateTime.now());
            triggerLogRepository.insert(entity);
        } catch (Exception e) {
            log.warn("Failed to write trigger log: source={} service={}", source, serviceName, e);
        }
    }

    /**
     * Paged trigger log query
     */
    public PageInfo<TriggerLogResp> page(TriggerLogPageReq req) {
        LambdaQueryWrapper<DeployTriggerLog> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(req.getSource())) {
            wrapper.eq(DeployTriggerLog::getSource, req.getSource());
        }
        if (StringUtils.hasText(req.getServiceName())) {
            wrapper.like(DeployTriggerLog::getServiceName, req.getServiceName());
        }
        if (StringUtils.hasText(req.getResult())) {
            wrapper.eq(DeployTriggerLog::getResult, req.getResult());
        }
        if (req.getBeginTime() != null) {
            wrapper.ge(DeployTriggerLog::getCreatedAt, toTime(req.getBeginTime()));
        }
        if (req.getEndTime() != null) {
            wrapper.le(DeployTriggerLog::getCreatedAt, toTime(req.getEndTime()));
        }
        wrapper.orderByDesc(DeployTriggerLog::getId);

        Page<DeployTriggerLog> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<DeployTriggerLog> resultPage = triggerLogRepository.selectPage(page, wrapper);
        return PageUtils.of(resultPage, this::toResp);
    }

    /**
     * Trigger configs and next fire times: all services with webhook or cron enabled
     */
    public List<TriggerScheduleResp> schedules() {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        wrapper.and(w -> w.eq(DeployService::getWebhookEnabled, 1).or().eq(DeployService::getCronEnabled, 1))
                .orderByAsc(DeployService::getSortOrder);
        List<DeployService> services = serviceRepository.selectList(wrapper);
        List<TriggerScheduleResp> list = new ArrayList<>(services.size());
        for (DeployService s : services) {
            TriggerScheduleResp.TriggerScheduleRespBuilder b = TriggerScheduleResp.builder()
                    .serviceId(s.getId())
                    .serviceName(s.getName())
                    .displayName(s.getDisplayName())
                    .status(s.getStatus())
                    .webhookEnabled(s.getWebhookEnabled())
                    .webhookBranch(s.getWebhookBranch())
                    .cronEnabled(s.getCronEnabled())
                    .cronExpression(s.getCronExpression());
            if (s.getCronEnabled() != null && s.getCronEnabled() == 1
                    && s.getStatus() != null && s.getStatus() == 1
                    && StringUtils.hasText(s.getCronExpression())
                    && CronExpression.isValidExpression(s.getCronExpression().trim())) {
                LocalDateTime next = CronExpression.parse(s.getCronExpression().trim()).next(LocalDateTime.now());
                b.nextFireTime(next == null ? null : next.format(FMT));
            }
            DeployTriggerLog last = triggerLogRepository.findLastByService(s.getId());
            if (last != null) {
                b.lastResult(last.getResult())
                        .lastTriggerAt(last.getCreatedAt() == null ? null : last.getCreatedAt().format(FMT));
            }
            list.add(b.build());
        }
        return list;
    }

    /**
     * Manual deploy trigger: creates an auto task on the service's default server and leaves an audit trail
     */
    public TriggerLogResp fire(TriggerFireReq req) {
        DeployService service = serviceRepository.selectById(req.getServiceId());
        String operator = operator();
        if (service == null) {
            record(SOURCE_MANUAL, req.getServiceId(), null, null, RESULT_FAILED, "service does not exist", null, operator);
            throw new IllegalArgumentException("Service does not exist: " + req.getServiceId());
        }
        if (service.getStatus() == null || service.getStatus() != 1) {
            record(SOURCE_MANUAL, service.getId(), service.getName(), null, RESULT_FAILED, "service disabled", null, operator);
            throw new IllegalStateException("Service [" + service.getName() + "] is disabled");
        }
        Long serverId = service.getDefaultServerId();
        if (serverId == null) {
            record(SOURCE_MANUAL, service.getId(), service.getName(), null, RESULT_FAILED, "no default deploy server configured", null, operator);
            throw new IllegalStateException("Service [" + service.getName() + "] has no default deploy server configured");
        }
        DeployServer server = serverRepository.selectById(serverId);
        if (server == null || server.getStatus() == null || server.getStatus() != 1) {
            record(SOURCE_MANUAL, service.getId(), service.getName(), null, RESULT_FAILED, "default server unavailable", null, operator);
            throw new IllegalStateException("Service [" + service.getName() + "] default server unavailable");
        }
        String deployTag = StringUtils.hasText(req.getDeployTag())
                ? req.getDeployTag().trim()
                : (service.getDefaultTag() == null ? "latest" : service.getDefaultTag());
        try {
            DeployTask task = taskManager.createAutoTask(service, serverId, server.getName(),
                    deployTag, SOURCE_MANUAL, operator);
            if (task == null) {
                record(SOURCE_MANUAL, service.getId(), service.getName(), null, RESULT_SKIPPED,
                        "service already has a deploy task running, skipped", null, operator);
                return TriggerLogResp.builder()
                        .source(SOURCE_MANUAL).serviceId(service.getId()).serviceName(service.getName())
                        .result(RESULT_SKIPPED).message("service already has a deploy task running, skipped")
                        .triggerBy(operator).createdAt(LocalDateTime.now().format(FMT)).build();
            }
            String msg = "Deploy task #" + task.getId() + " created (tag=" + deployTag + ")";
            record(SOURCE_MANUAL, service.getId(), service.getName(), null, RESULT_SUCCESS, msg, task.getId(), operator);
            return TriggerLogResp.builder()
                    .source(SOURCE_MANUAL).serviceId(service.getId()).serviceName(service.getName())
                    .result(RESULT_SUCCESS).message(msg).taskId(task.getId())
                    .triggerBy(operator).createdAt(LocalDateTime.now().format(FMT)).build();
        } catch (Exception e) {
            record(SOURCE_MANUAL, service.getId(), service.getName(), null, RESULT_FAILED,
                    "trigger error: " + e.getMessage(), null, operator);
            throw e;
        }
    }

    private TriggerLogResp toResp(DeployTriggerLog e) {
        return TriggerLogResp.builder()
                .id(e.getId())
                .source(e.getSource())
                .serviceId(e.getServiceId())
                .serviceName(e.getServiceName())
                .branch(e.getBranch())
                .result(e.getResult())
                .message(e.getMessage())
                .taskId(e.getTaskId())
                .triggerBy(e.getTriggerBy())
                .createdAt(e.getCreatedAt() == null ? null : e.getCreatedAt().format(FMT))
                .build();
    }

    private String operator() {
        String account = UserContext.getAccount();
        return account == null || account.isBlank() ? "system" : account;
    }

    private LocalDateTime toTime(Long epochMillis) {
        return Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime();
    }
}
