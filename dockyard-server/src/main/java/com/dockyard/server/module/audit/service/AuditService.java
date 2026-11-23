package com.dockyard.server.module.audit.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.InstanceId;
import com.dockyard.server.common.Strings;
import com.dockyard.server.module.audit.repository.DeployAuditRepository;
import com.dockyard.server.domain.entity.DeployAudit;
import com.dockyard.server.domain.dto.req.AuditListReq;
import com.dockyard.server.domain.dto.resp.AuditResp;
import jakarta.servlet.http.HttpServletRequest;
import lombok.Builder;
import lombok.Getter;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.context.request.RequestAttributes;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Operation audit: key actions persisted to DB (record failures never affect business), with paged query
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AuditService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Execution result: the business method returned normally */
    public static final String STATUS_SUCCESS = "success";

    /** Execution result: the business method threw (see error_msg for the failure reason) */
    public static final String STATUS_FAILED = "failed";

    /** Detail/error column length (t_deploy_audit.detail and error_msg are both VARCHAR(500)) */
    private static final int DETAIL_MAX = 500;

    /** Before/after snapshot column length (TEXT, capped at 2000 chars per row) */
    private static final int SNAPSHOT_MAX = 2000;

    /** Request URI column length */
    private static final int URI_MAX = 256;

    /** Export category for unregistered actions */
    private static final String CATEGORY_OTHER = "Other";

    /**
     * Action registry: action -&gt; business category.
     * <p>
     * Used only for classification and display (the CSV export category column and the hint log for
     * unregistered actions), <b>never for storage validation</b>: actions outside this list are stored
     * as usual and fall into "Other". Historically this was a whitelist, where unregistered high-risk
     * actions (e.g. config_export, group_rerun, notify_channel_save) were silently dropped, so it became
     * "classify only, never filter". When adding actions, update this table and the front-end mappings.
     */
    private static final Map<String, String> ACTION_CATEGORIES = new LinkedHashMap<>();

    static {
        register("Deploy task", "task_create", "task_retry", "task_rollback", "task_promote",
                "task_approve", "task_batch_approve", "task_reject", "task_cancel", "task_batch_cancel");
        register("Service config", "service_save", "service_copy", "service_delete", "service_cron_run",
                "service_env_save", "service_webhook_rotate", "service_webhook_reveal");
        register("Deploy env", "env_save", "env_delete");
        register("Service group", "group_save", "group_delete", "group_publish", "group_rerun");
        register("Toolchain", "toolchain_save", "toolchain_delete", "toolchain_reprobe", "toolchain_reprobe_all");
        register("Credential", "credential_save", "credential_delete");
        register("Server", "server_save", "server_delete", "server_test_ssh", "server_test_ssh_params");
        register("Role & permission", "role_save", "role_delete");
        register("User", "user_save", "user_delete", "user_reset_password");
        register("API Token", "api_token_create", "api_token_revoke");
        register("Notification & alert", "notify_channel_save", "notify_channel_delete", "notify_channel_reveal",
                "alert_rule_save", "alert_rule_delete", "patrol_run");
        register("Trigger", "trigger_fire");
        register("Config import/export", "config_import", "config_export");
        register("System maintenance", "disk_cleanup");
    }

    private static void register(String category, String... actions) {
        for (String action : actions) {
            ACTION_CATEGORIES.put(action, category);
        }
    }

    /**
     * Business category of an action (unregistered actions return "Other"; display only, no storage impact)
     */
    public static String categoryOf(String action) {
        String category = action == null ? null : ACTION_CATEGORIES.get(action);
        return category == null ? CATEGORY_OTHER : category;
    }

    private final DeployAuditRepository auditRepository;

    /**
     * Records an audit entry (success semantics, exceptions swallowed internally, never affects the
     * main business flow)
     *
     * @param action     action identifier (register it in ACTION_CATEGORIES when possible; unregistered
     *                   actions are stored anyway)
     * @param targetType target type: task/service/toolchain/system
     * @param targetId   target ID (null for system-level actions)
     * @param targetName target name
     * @param detail     detail summary
     */
    public void record(String action, String targetType, Long targetId, String targetName, String detail) {
        record(action, targetType, targetId, targetName, detail, null);
    }

    /**
     * Records an audit entry (with execution context: duration, failure reason, before/after snapshots)
     * <p>
     * Storage stays synchronous; any exception is swallowed here and logged at error level (with action,
     * target, operator etc. for diagnosis) — an audit failure must never become a business failure;
     * since storage is synchronous, when the caller runs inside a transaction this entry lives and dies
     * with it; for "record even on failure" scenarios, {@code AuditLogAspect} adds a supplementary entry
     * at the HTTP layer
     *
     * @param extra execution context, may be null (equivalent to success with no duration/snapshot)
     */
    public void record(String action, String targetType, Long targetId, String targetName, String detail,
                       AuditExtra extra) {
        boolean success = extra == null || extra.isSuccess();
        String operator = null;
        try {
            if (!ACTION_CATEGORIES.containsKey(action)) {
                // Unregistered actions are no longer dropped; only a hint to complete the category table,
                // so high-risk actions never silently lose auditing
                log.info("Audit action has no registered category, stored as \"{}\": {}", CATEGORY_OTHER, action);
            }
            DeployAudit audit = new DeployAudit();
            audit.setAction(action);
            audit.setTargetType(targetType);
            audit.setTargetId(targetId);
            audit.setTargetName(Strings.truncate(targetName, 128));
            audit.setDetail(Strings.truncate(detail, DETAIL_MAX));
            String account = UserContext.getAccount();
            operator = account == null || account.isBlank() ? "system" : account;
            audit.setOperator(operator);
            audit.setOperatorIp(currentIp());
            audit.setStatus(success ? STATUS_SUCCESS : STATUS_FAILED);
            audit.setInstanceId(InstanceId.CURRENT);
            fillRequestContext(audit);
            if (extra != null) {
                audit.setDurationMs(extra.getDurationMillis());
                audit.setErrorMsg(Strings.truncate(extra.getError(), DETAIL_MAX));
                audit.setBeforeSnapshot(Strings.truncate(extra.getBefore(), SNAPSHOT_MAX));
                audit.setAfterSnapshot(Strings.truncate(extra.getAfter(), SNAPSHOT_MAX));
            }
            audit.setCreatedAt(LocalDateTime.now());
            auditRepository.insert(audit);
        } catch (Exception e) {
            // Audit write failures must be swallowed (an audit failure must never become a business
            // failure), but leave enough context for diagnosis
            log.error("Failed to write audit log action={} category={} targetType={} targetId={} targetName={} operator={} status={}",
                    action, categoryOf(action), targetType, targetId, targetName, operator,
                    success ? STATUS_SUCCESS : STATUS_FAILED, e);
        }
    }

    /**
     * Paged query
     */
    public PageInfo<AuditResp> page(AuditListReq req) {
        int pageNum = req.getPageNum() == null ? 1 : req.getPageNum();
        int pageSize = req.getPageSize() == null ? 10 : req.getPageSize();
        Page<DeployAudit> page = new Page<>(pageNum, pageSize);
        Page<DeployAudit> resultPage = auditRepository.selectPage(page, buildWrapper(req));
        return PageInfo.<AuditResp>builder()
                .pageNum(pageNum)
                .pageSize(pageSize)
                .total(resultPage.getTotal())
                .list(resultPage.getRecords().stream().map(AuditService::toResp).toList())
                .build();
    }

    /**
     * Export cap: pulling too many rows at once would blow up memory
     */
    private static final int EXPORT_LIMIT = 50000;

    /**
     * Exports CSV (UTF-8 + BOM so Excel renders it correctly), written to the given output stream
     */
    public void writeCsv(AuditListReq req, OutputStream out) throws IOException {
        Page<DeployAudit> page = new Page<>(1, EXPORT_LIMIT);
        page.setSearchCount(false);
        List<DeployAudit> list = auditRepository.selectPage(page, buildWrapper(req)).getRecords();
        StringBuilder sb = new StringBuilder();
        sb.append("ID,Category,Action,Result,TargetType,TargetId,TargetName,Detail,Error,Request,DurationMs,Operator,OperatorIp,Instance,Time\n");
        for (DeployAudit audit : list) {
            sb.append(audit.getId()).append(',')
              .append(csvCell(categoryOf(audit.getAction()))).append(',')
              .append(csvCell(audit.getAction())).append(',')
              .append(csvCell(audit.getStatus())).append(',')
              .append(csvCell(audit.getTargetType())).append(',')
              .append(audit.getTargetId() == null ? "" : audit.getTargetId()).append(',')
              .append(csvCell(audit.getTargetName())).append(',')
              .append(csvCell(audit.getDetail())).append(',')
              .append(csvCell(audit.getErrorMsg())).append(',')
              .append(csvCell(requestLabel(audit))).append(',')
              .append(audit.getDurationMs() == null ? "" : audit.getDurationMs()).append(',')
              .append(csvCell(audit.getOperator())).append(',')
              .append(csvCell(audit.getOperatorIp())).append(',')
              .append(csvCell(audit.getInstanceId())).append(',')
              .append(csvCell(audit.getCreatedAt() == null ? null : audit.getCreatedAt().format(FMT)))
              .append('\n');
        }
        // UTF-8 BOM
        out.write(new byte[]{(byte) 0xEF, (byte) 0xBB, (byte) 0xBF});
        out.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        out.flush();
    }

    /**
     * Builds query conditions (shared by paging and export)
     */
    private LambdaQueryWrapper<DeployAudit> buildWrapper(AuditListReq req) {
        LambdaQueryWrapper<DeployAudit> wrapper = new LambdaQueryWrapper<>();
        wrapper.eq(req.getAction() != null && !req.getAction().isBlank(), DeployAudit::getAction, req.getAction())
               .like(req.getOperator() != null && !req.getOperator().isBlank(),
                       DeployAudit::getOperator, req.getOperator())
               .eq(req.getTargetType() != null && !req.getTargetType().isBlank(),
                       DeployAudit::getTargetType, req.getTargetType())
               .eq(req.getTargetId() != null, DeployAudit::getTargetId, req.getTargetId())
               .ge(req.getBeginTime() != null, DeployAudit::getCreatedAt, toTime(req.getBeginTime()))
               .le(req.getEndTime() != null, DeployAudit::getCreatedAt, toTime(req.getEndTime()))
               .orderByDesc(DeployAudit::getId);
        return wrapper;
    }

    /**
     * Epoch-millis to local time; wrapper condition args are evaluated eagerly (called even when null),
     * so null must be tolerated
     */
    private LocalDateTime toTime(Long epochMillis) {
        return epochMillis == null ? null
                : Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

    /**
     * CSV cell escaping: values containing comma/quote/newline are double-quoted, with inner quotes doubled
     */
    private static String csvCell(String value) {
        if (value == null) {
            return "";
        }
        boolean needQuote = value.indexOf(',') >= 0 || value.indexOf('"') >= 0
                || value.indexOf('\n') >= 0 || value.indexOf('\r') >= 0;
        String escaped = value.replace("\"", "\"\"");
        return needQuote ? "\"" + escaped + "\"" : escaped;
    }

    /**
     * Request column text for export, e.g. POST /api/deploy/cancel
     */
    private static String requestLabel(DeployAudit audit) {
        if (audit.getRequestUri() == null) {
            return null;
        }
        return (audit.getRequestMethod() == null ? "" : audit.getRequestMethod() + " ") + audit.getRequestUri();
    }

    private static AuditResp toResp(DeployAudit audit) {
        return AuditResp.builder()
                .id(audit.getId())
                .action(audit.getAction())
                .targetType(audit.getTargetType())
                .targetId(audit.getTargetId())
                .targetName(audit.getTargetName())
                .detail(audit.getDetail())
                .operator(audit.getOperator())
                .operatorIp(audit.getOperatorIp())
                .status(audit.getStatus())
                .requestMethod(audit.getRequestMethod())
                .requestUri(audit.getRequestUri())
                .durationMs(audit.getDurationMs())
                .errorMsg(audit.getErrorMsg())
                .beforeSnapshot(audit.getBeforeSnapshot())
                .afterSnapshot(audit.getAfterSnapshot())
                .instanceId(audit.getInstanceId())
                .createdAt(audit.getCreatedAt() == null ? null : audit.getCreatedAt().format(FMT))
                .build();
    }

    /**
     * Current HTTP request (null on non-request threads such as cron jobs or webhooks)
     */
    private HttpServletRequest currentRequest() {
        try {
            RequestAttributes attrs = RequestContextHolder.getRequestAttributes();
            return attrs instanceof ServletRequestAttributes servletAttrs ? servletAttrs.getRequest() : null;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * Fills request method and URI (left empty outside HTTP contexts)
     */
    private void fillRequestContext(DeployAudit audit) {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return;
        }
        audit.setRequestMethod(Strings.truncate(request.getMethod(), 16));
        audit.setRequestUri(Strings.truncate(request.getRequestURI(), URI_MAX));
    }

    /**
     * Current request IP (X-Forwarded-For first; null outside HTTP contexts)
     */
    private String currentIp() {
        HttpServletRequest request = currentRequest();
        if (request == null) {
            return null;
        }
        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded != null && !forwarded.isBlank()) {
            return forwarded.split(",")[0].trim();
        }
        return request.getRemoteAddr();
    }

    /**
     * Audit extension context: result, duration, and before/after snapshots, filled by the aspect or
     * manual instrumentation as needed.
     * <p>
     * Snapshots are filled only when the instrumentation already holds the data at hand — no extra DB
     * queries or business intrusion for them
     */
    @Getter
    @Builder
    public static class AuditExtra {

        /** Whether the business succeeded (defaults to true; the aspect sets false and attaches error on failure) */
        @Builder.Default
        private final boolean success = true;

        /** Failure summary (exception type + message, truncated before storage, no stack trace) */
        private final String error;

        /** Business method duration (ms; null when not measured) */
        private final Long durationMillis;

        /** Snapshot before the change */
        private final String before;

        /** Snapshot after the change */
        private final String after;

        /**
         * Success with measured duration
         */
        public static AuditExtra ofDuration(long durationMillis) {
            return AuditExtra.builder().durationMillis(durationMillis).build();
        }

        /**
         * Failure: exception summary and duration only
         */
        public static AuditExtra ofFailure(String error, Long durationMillis) {
            return AuditExtra.builder().success(false).error(error).durationMillis(durationMillis).build();
        }
    }
}
