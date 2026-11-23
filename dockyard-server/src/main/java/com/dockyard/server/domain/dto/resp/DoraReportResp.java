package com.dockyard.server.domain.dto.resp;

import lombok.Builder;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Deployment efficiency (DORA) report response
 * <p>
 * Includes deployment frequency (daily), success rate, average deployment cost and
 * average time to restore (MTTR, interval from a failure to the next successful
 * deployment of the same service).
 */
@Data
@Builder
public class DoraReportResp implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Statistics window in days
     */
    private Integer days;

    /**
     * Total tasks (including in-progress)
     */
    private Long totalDeploy;

    /**
     * Success count
     */
    private Long successCount;

    /**
     * Failure count
     */
    private Long failedCount;

    /**
     * Cancel count
     */
    private Long canceledCount;

    /**
     * Interrupted count (tasks converged because their executor instance went
     * offline or the lease expired): counted in the total but excluded from the
     * success-rate denominator. Tracked separately so the gap in
     * "total != success + failed + canceled" has a clear origin instead of
     * looking like a statistics omission
     */
    private Long interruptedCount;

    /**
     * Success rate (0~100; denominator = success + failed; canceled and
     * interrupted are excluded, same convention as the dashboard)
     */
    private Double successRate;

    /**
     * Rollback task count
     */
    private Long rollbackCount;

    /**
     * Average deployment cost (milliseconds, successful tasks only)
     */
    private Long avgCostMs;

    /**
     * Average time to restore (minutes, from a failed task to the next
     * successful deployment of the same service; null when no samples)
     */
    private Double mttrMinutes;

    /**
     * Daily buckets (ascending, missing dates zero-filled)
     */
    private List<DailyBucket> daily;

    /**
     * Per-service buckets (descending by task count)
     */
    private List<ServiceBucket> byService;

    /**
     * Single-day statistics bucket
     */
    @Data
    @Builder
    public static class DailyBucket implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * Date (yyyy-MM-dd)
         */
        private String date;

        /**
         * Total tasks
         */
        private Long total;

        /**
         * Success count
         */
        private Long success;

        /**
         * Failure count
         */
        private Long failed;
    }

    /**
     * Per-service statistics bucket
     */
    @Data
    @Builder
    public static class ServiceBucket implements Serializable {

        private static final long serialVersionUID = 1L;

        /**
         * Service ID
         */
        private Long serviceId;

        /**
         * Service name
         */
        private String serviceName;

        /**
         * Total tasks
         */
        private Long total;

        /**
         * Success count
         */
        private Long success;

        /**
         * Failure count
         */
        private Long failed;

        /**
         * Cancel count (excluded from the success-rate denominator, same convention as the global one)
         */
        private Long canceled;

        /**
         * Interrupted count (excluded from the success-rate denominator, only explains the total gap)
         */
        private Long interrupted;

        /**
         * Success rate (0~100)
         */
        private Double successRate;

        /**
         * Average deployment cost (milliseconds, successful tasks only)
         */
        private Long avgCostMs;
    }
}
