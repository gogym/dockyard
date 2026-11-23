package com.dockyard.server.module.deploy.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dockyard.server.module.deploy.repository.DeployTaskRepository;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.dto.req.DoraReportReq;
import com.dockyard.server.domain.dto.resp.DoraReportResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import com.dockyard.server.common.TaskStatus;

/**
 * DORA report service: aggregates deploy frequency / success rate / average duration / MTTR
 * from task history
 * <p>
 * Metric definitions:
 * <ul>
 * <li>Deploy frequency: count of successful tasks (all actions except rollback)</li>
 * <li>Success rate: success / (success + failed + canceled)</li>
 * <li>MTTR: mean interval from a failed task's end to the same service's next successful deploy
 * (null when there is no recovery sample)</li>
 * <li>Lead time for changes depends on VCS data; presented as "average deploy duration" for now</li>
 * </ul>
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DoraReportService {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private final DeployTaskRepository taskRepository;

    /**
     * Aggregated report
     */
    public DoraReportResp report(DoraReportReq req) {
        int days = req.getDays() == null ? 30 : Math.min(Math.max(req.getDays(), 1), 180);
        LocalDate beginDate = LocalDate.now().minusDays(days - 1L);
        LocalDateTime begin = beginDate.atStartOfDay();

        LambdaQueryWrapper<DeployTask> wrapper = new LambdaQueryWrapper<>();
        wrapper.ge(DeployTask::getCreatedAt, begin);
        if (req.getServiceId() != null && req.getServiceId() > 0) {
            wrapper.eq(DeployTask::getServiceId, req.getServiceId());
        }
        if (req.getEnvId() != null && req.getEnvId() > 0) {
            wrapper.eq(DeployTask::getEnvId, req.getEnvId());
        }
        List<DeployTask> tasks = taskRepository.selectList(wrapper);

        long total = tasks.size();
        long success = 0;
        long failed = 0;
        long canceled = 0;
        long interrupted = 0;
        long rollback = 0;
        long costSum = 0;
        long costCount = 0;

        // Daily buckets (TreeMap keeps ascending order, missing dates zero-filled)
        Map<String, DoraReportResp.DailyBucket> daily = new TreeMap<>();
        for (int i = 0; i < days; i++) {
            String date = beginDate.plusDays(i).format(DAY);
            daily.put(date, DoraReportResp.DailyBucket.builder().date(date).total(0L).success(0L).failed(0L).build());
        }

        // Per-service buckets
        Map<Long, DoraReportResp.ServiceBucket> byService = new HashMap<>();

        // Per-service duration sums ([0]=sum, [1]=count, for averages)
        Map<Long, long[]> costByService = new HashMap<>();

        // Success task creation times (grouped by service, for MTTR)
        Map<Long, List<LocalDateTime>> successTimesByService = new HashMap<>();

        for (DeployTask task : tasks) {
            String date = task.getCreatedAt() == null ? beginDate.format(DAY) : task.getCreatedAt().toLocalDate().format(DAY);
            DoraReportResp.DailyBucket bucket = daily.get(date);
            if (bucket == null) {
                bucket = DoraReportResp.DailyBucket.builder().date(date).total(0L).success(0L).failed(0L).build();
                daily.put(date, bucket);
            }
            bucket.setTotal(bucket.getTotal() + 1);

            DoraReportResp.ServiceBucket sb = byService.computeIfAbsent(task.getServiceId(), k ->
                    DoraReportResp.ServiceBucket.builder()
                            .serviceId(task.getServiceId())
                            .serviceName(task.getServiceName())
                            .total(0L).success(0L).failed(0L).canceled(0L).interrupted(0L).build());
            sb.setTotal(sb.getTotal() + 1);

            String status = task.getStatus() == null ? "" : task.getStatus();
            switch (status) {
                case TaskStatus.SUCCESS -> {
                    success++;
                    bucket.setSuccess(bucket.getSuccess() + 1);
                    sb.setSuccess(sb.getSuccess() + 1);
                    if (task.getCostMs() != null && task.getCostMs() >= 0) {
                        costSum += task.getCostMs();
                        costCount++;
                        if (task.getServiceId() != null) {
                            long[] sc = costByService.computeIfAbsent(task.getServiceId(), k -> new long[2]);
                            sc[0] += task.getCostMs();
                            sc[1]++;
                        }
                    }
                    if (task.getServiceId() != null) {
                        successTimesByService.computeIfAbsent(task.getServiceId(), k -> new ArrayList<>())
                                .add(task.getCreatedAt() == null ? LocalDateTime.now() : task.getCreatedAt());
                    }
                }
                case TaskStatus.FAILED -> {
                    failed++;
                    bucket.setFailed(bucket.getFailed() + 1);
                    sb.setFailed(sb.getFailed() + 1);
                }
                case TaskStatus.CANCELED -> {
                    canceled++;
                    sb.setCanceled(sb.getCanceled() + 1);
                }
                case TaskStatus.INTERRUPTED -> {
                    // Terminal state converged from instance loss / lease expiry: counted separately from business failures, total only, never in the denominator
                    interrupted++;
                    sb.setInterrupted(sb.getInterrupted() + 1);
                }
                default -> {
                    // pending/running/awaiting_approval: counted in totals only, not in the finished scope
                }
            }
            if ("rollback".equals(task.getTriggerType())) {
                rollback++;
            }
        }

        // Success-rate denominator counts only deployments that reached a verdict (success+failed):
        // manual cancels have no verdict and interruptions are platform-side drops; both are shown
        // separately as canceledCount/interruptedCount and kept out of the rate (same scope as the
        // dashboard)
        long finished = success + failed;
        double successRate = finished == 0 ? 0 : Math.round(success * 1000.0 / finished) / 10.0;
        Long avgCostMs = costCount == 0 ? null : costSum / costCount;

        // Fill per-service rates and averages
        List<DoraReportResp.ServiceBucket> serviceBuckets = new ArrayList<>(byService.values());
        for (DoraReportResp.ServiceBucket sb : serviceBuckets) {
            // Denominator scope must match the global success rate above, otherwise service rows contradict the headline rate in the same report
            long sbFinished = sb.getSuccess() + sb.getFailed();
            sb.setSuccessRate(sbFinished == 0 ? 0 : Math.round(sb.getSuccess() * 1000.0 / sbFinished) / 10.0);
            long[] sc = costByService.get(sb.getServiceId());
            sb.setAvgCostMs(sc == null || sc[1] == 0 ? null : sc[0] / sc[1]);
        }
        serviceBuckets.sort(Comparator.comparingLong(DoraReportResp.ServiceBucket::getTotal).reversed());

        return DoraReportResp.builder()
                .days(days)
                .totalDeploy(total)
                .successCount(success)
                .failedCount(failed)
                .canceledCount(canceled)
                .interruptedCount(interrupted)
                .successRate(successRate)
                .rollbackCount(rollback)
                .avgCostMs(avgCostMs)
                .mttrMinutes(calcMttr(tasks, successTimesByService))
                .daily(new ArrayList<>(daily.values()))
                .byService(serviceBuckets)
                .build();
    }

    /**
     * MTTR: mean interval in minutes from each failed task to the same service's next successful
     * deploy; based on the failed task's end time (falls back to creation time when missing),
     * returns null with no recovery sample
     */
    private Double calcMttr(List<DeployTask> tasks, Map<Long, List<LocalDateTime>> successTimesByService) {
        for (List<LocalDateTime> times : successTimesByService.values()) {
            times.sort(Comparator.naturalOrder());
        }
        long minutesSum = 0;
        int sample = 0;
        for (DeployTask task : tasks) {
            if (!TaskStatus.FAILED.equals(task.getStatus()) || task.getServiceId() == null) {
                continue;
            }
            List<LocalDateTime> times = successTimesByService.get(task.getServiceId());
            if (times == null || times.isEmpty()) {
                continue;
            }
            LocalDateTime base = task.getEndTime() != null ? task.getEndTime() : task.getCreatedAt();
            if (base == null) {
                continue;
            }
            LocalDateTime nextSuccess = null;
            for (LocalDateTime t : times) {
                if (t.isAfter(base)) {
                    nextSuccess = t;
                    break;
                }
            }
            if (nextSuccess == null) {
                continue;
            }
            long minutes = Math.max(0, Duration.between(base, nextSuccess).toMinutes());
            minutesSum += minutes;
            sample++;
        }
        return sample == 0 ? null : Math.round(minutesSum * 10.0 / sample) / 10.0;
    }
}
