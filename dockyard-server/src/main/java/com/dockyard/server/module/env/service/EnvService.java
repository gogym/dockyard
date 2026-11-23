package com.dockyard.server.module.env.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.module.env.repository.DeployEnvRepository;
import com.dockyard.server.module.env.repository.DeployServiceEnvRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.user.service.PermissionService;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.entity.DeployEnv;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployServiceEnv;
import com.dockyard.server.domain.dto.req.EnvSaveReq;
import com.dockyard.server.domain.dto.req.ServiceEnvSaveReq;
import com.dockyard.server.domain.dto.resp.EnvResp;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Deploy environment management: env CRUD, freeze windows/release windows, service×env configuration.
 * <p>
 * Env constraints (freeze/window/approval) apply only to deployments whose "target server belongs to
 * an env"; servers not assigned to an env (server.envId empty) keep the original behavior.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EnvService {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private final DeployEnvRepository envRepository;
    private final DeployServiceEnvRepository serviceEnvRepository;
    private final DeployServerRepository serverRepository;
    private final DeployServiceRepository serviceRepository;
    private final AuditService auditService;
    private final PermissionService permissionService;

    // ==================== Env CRUD ====================

    /**
     * Env list (sort field ascending, lazy unfreezing included)
     */
    public List<EnvResp> list() {
        return envRepository.selectList(new LambdaQueryWrapper<DeployEnv>()
                        .orderByAsc(DeployEnv::getSortOrder)
                        .orderByAsc(DeployEnv::getId))
                .stream().map(this::lazyUnfreeze).map(EnvService::toResp).toList();
    }

    /**
     * Saves an env (create/edit): code uniqueness and promotion-source validity validation
     */
    public EnvResp save(EnvSaveReq req) {
        String code = req.getCode().trim();
        LambdaQueryWrapper<DeployEnv> dupWrapper = new LambdaQueryWrapper<>();
        dupWrapper.eq(DeployEnv::getCode, code);
        if (req.getId() != null) {
            dupWrapper.ne(DeployEnv::getId, req.getId());
        }
        if (envRepository.selectCount(dupWrapper) > 0) {
            throw new IllegalArgumentException("Environment code already exists: " + code);
        }

        // Promotion source: must not point at itself and must exist
        Long promoteFrom = req.getPromoteFrom();
        if (promoteFrom != null) {
            if (req.getId() != null && promoteFrom.equals(req.getId())) {
                throw new IllegalArgumentException("The promotion source cannot be the env itself");
            }
            if (envRepository.selectById(promoteFrom) == null) {
                throw new IllegalArgumentException("Promotion source env not found: " + promoteFrom);
            }
        }

        // Start/end times are required when the window is enabled
        if (req.getWindowEnabled() != null && req.getWindowEnabled() == 1
                && (isBlank(req.getWindowStart()) || isBlank(req.getWindowEnd()))) {
            throw new IllegalArgumentException("Window start/end times are required when enabling the release window");
        }

        DeployEnv env = req.getId() == null ? new DeployEnv() : mustGet(req.getId());
        int requireApproval = req.getRequireApproval() != null && req.getRequireApproval() == 1 ? 1 : 0;
        if (requireApproval == 0 && env.getRequireApproval() != null && env.getRequireApproval() == 1) {
            // Disabling approval for an entire env releases publishing for every service in it; it must
            // require the same permission as execution approval, otherwise someone with only env-config
            // permission could dismantle the approval gate they are also subject to
            PermissionService.AuthInfo operator = permissionService.resolve(UserContext.getUserId());
            if (!operator.hasPermission(Permissions.DEPLOY_APPROVE)) {
                throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                        "Disabling publish approval for this env requires the approval permission (" + Permissions.DEPLOY_APPROVE + ")");
            }
        }
        env.setCode(code);
        env.setName(req.getName().trim());
        env.setSortOrder(req.getSortOrder() == null ? 0 : req.getSortOrder());
        env.setPromoteFrom(promoteFrom);
        env.setRequireApproval(requireApproval);
        env.setWindowEnabled(req.getWindowEnabled() != null && req.getWindowEnabled() == 1 ? 1 : 0);
        env.setWindowStart(parseTime(req.getWindowStart()));
        env.setWindowEnd(parseTime(req.getWindowEnd()));
        env.setWindowDays(isBlank(req.getWindowDays()) ? null : req.getWindowDays().trim());
        boolean wasFrozen = env.getFrozen() != null && env.getFrozen() == 1;
        boolean willFreeze = req.getFrozen() != null && req.getFrozen() == 1;
        env.setFrozen(willFreeze ? 1 : 0);
        env.setFrozenReason(willFreeze ? req.getFrozenReason() : null);
        env.setFreezeUntil(willFreeze ? toTime(req.getFreezeUntil()) : null);
        env.setStatus(req.getId() == null ? 1 : env.getStatus());
        if (req.getId() == null) {
            env.setCreatedAt(LocalDateTime.now());
        }
        env.setUpdatedAt(LocalDateTime.now());
        if (req.getId() == null) {
            envRepository.insert(env);
        } else {
            envRepository.updateById(env);
        }
        String detail = willFreeze && !wasFrozen
                ? "Froze env" + (req.getFrozenReason() == null || req.getFrozenReason().isBlank()
                        ? "" : ": " + req.getFrozenReason())
                : wasFrozen && !willFreeze ? "Unfroze env" : "Saved env";
        auditService.record("env_save", "env", env.getId(), env.getName(), detail);
        log.info("Saved env id={} code={} frozen={} by={}", env.getId(), env.getCode(), env.getFrozen(), operator());
        return toResp(env);
    }

    /**
     * Deletes an env (rejected when referenced by servers or service-env config)
     */
    public void delete(Long id) {
        DeployEnv env = mustGet(id);
        LambdaQueryWrapper<DeployServer> serverWrapper = new LambdaQueryWrapper<>();
        serverWrapper.eq(DeployServer::getEnvId, id);
        if (serverRepository.selectCount(serverWrapper) > 0) {
            throw new IllegalStateException("Servers are still assigned to this env; reassign them first");
        }
        LambdaQueryWrapper<DeployServiceEnv> cfgWrapper = new LambdaQueryWrapper<>();
        cfgWrapper.eq(DeployServiceEnv::getEnvId, id);
        if (serviceEnvRepository.selectCount(cfgWrapper) > 0) {
            throw new IllegalStateException("Service configs still reference this env; remove the related service-env config first");
        }
        envRepository.deleteById(id);
        auditService.record("env_delete", "env", env.getId(), env.getName(), "Deleted env");
        log.info("Deleted env id={} code={} by={}", env.getId(), env.getCode(), operator());
    }

    // ==================== Deploy-chain guards ====================

    /**
     * Whether the deploy action is allowed by the env of the target server (only constrains update-type
     * actions; rollback/stop/start are unrestricted)
     *
     * @return null=allowed; otherwise the rejection reason
     */
    public String checkUpdateAllowed(Long serverId) {
        if (serverId == null) {
            return null;
        }
        DeployServer server = serverRepository.selectById(serverId);
        if (server == null || server.getEnvId() == null) {
            return null;
        }
        DeployEnv env = envRepository.selectById(server.getEnvId());
        if (env == null) {
            return null;
        }
        if (env.getFrozen() != null && env.getFrozen() == 1) {
            return "Env [" + env.getName() + "] is frozen"
                    + (env.getFrozenReason() == null || env.getFrozenReason().isBlank()
                        ? "" : ": " + env.getFrozenReason());
        }
        if (env.getWindowEnabled() != null && env.getWindowEnabled() == 1
                && !inWindow(LocalDateTime.now(), env)) {
            return "Env [" + env.getName() + "] is outside its release window now ("
                    + fmtTime(env.getWindowStart()) + "-" + fmtTime(env.getWindowEnd()) + ")";
        }
        return null;
    }

    /**
     * Whether the target server's env enforces approval (called only when freeze/window interception
     * returns null)
     */
    public boolean envRequireApproval(Long serverId) {
        if (serverId == null) {
            return false;
        }
        DeployServer server = serverRepository.selectById(serverId);
        if (server == null || server.getEnvId() == null) {
            return false;
        }
        DeployEnv env = envRepository.selectById(server.getEnvId());
        return env != null && env.getRequireApproval() != null && env.getRequireApproval() == 1;
    }

    /**
     * Env ID of the target server (null when unassigned)
     */
    public Long envIdOfServer(Long serverId) {
        if (serverId == null) {
            return null;
        }
        DeployServer server = serverRepository.selectById(serverId);
        return server == null ? null : server.getEnvId();
    }

    /**
     * Whether now falls within the env's release window (cross-midnight windows supported, e.g. 22:00-06:00)
     */
    private boolean inWindow(LocalDateTime now, DeployEnv env) {
        if (env.getWindowDays() != null && !env.getWindowDays().isBlank()) {
            int day = now.getDayOfWeek().getValue();
            boolean dayMatched = false;
            for (String part : env.getWindowDays().split(",")) {
                if (part.trim().equals(String.valueOf(day))) {
                    dayMatched = true;
                    break;
                }
            }
            if (!dayMatched) {
                return false;
            }
        }
        LocalTime start = env.getWindowStart();
        LocalTime end = env.getWindowEnd();
        if (start == null || end == null) {
            return true;
        }
        LocalTime nowTime = now.toLocalTime();
        if (start.isAfter(end)) {
            // Cross-midnight: e.g. 22:00-06:00
            return !nowTime.isBefore(start) || !nowTime.isAfter(end);
        }
        return !nowTime.isBefore(start) && !nowTime.isAfter(end);
    }

    // ==================== Service×env config ====================

    /**
     * The service's env configs (sorted by env)
     */
    public List<EnvResp.ServiceEnvItem> listServiceEnv(Long serviceId) {
        Map<Long, DeployEnv> envMap = envMap();
        return serviceEnvRepository.selectList(new LambdaQueryWrapper<DeployServiceEnv>()
                        .eq(DeployServiceEnv::getServiceId, serviceId))
                .stream()
                .sorted(java.util.Comparator.comparing(item ->
                        envMap.containsKey(item.getEnvId())
                                ? safeOrder(envMap.get(item.getEnvId())) : Integer.MAX_VALUE))
                .map(item -> {
                    DeployEnv env = envMap.get(item.getEnvId());
                    return EnvResp.ServiceEnvItem.builder()
                            .envId(item.getEnvId())
                            .envCode(env == null ? null : env.getCode())
                            .envName(env == null ? null : env.getName())
                            .serverId(item.getServerId())
                            .tag(item.getTag())
                            .profile(item.getProfile())
                            .build();
                })
                .toList();
    }

    /**
     * Saves the service's env config (full overwrite; every item validated for env/server validity and
     * env uniqueness)
     * <p>
     * The overwrite must delete-then-insert inside one transaction: if an item fails midway and the
     * deleted old config is not rolled back, the service's deploy config would keep only part of its
     * environments, and the next release would run with missing env defaults
     */
    @Transactional
    public void saveServiceEnv(ServiceEnvSaveReq req) {
        if (serviceRepository.selectById(req.getServiceId()) == null) {
            throw new IllegalArgumentException("Service not found: " + req.getServiceId());
        }
        Map<Long, DeployEnv> envMap = envMap();
        List<DeployServiceEnv> next = new ArrayList<>();
        java.util.Set<Long> seenEnvs = new java.util.HashSet<>();
        for (ServiceEnvSaveReq.ServiceEnvItemReq item : req.getItems()) {
            if (!seenEnvs.add(item.getEnvId())) {
                throw new IllegalArgumentException("Duplicate env in the config: " + item.getEnvId());
            }
            DeployEnv env = envMap.get(item.getEnvId());
            if (env == null) {
                throw new IllegalArgumentException("Env not found: " + item.getEnvId());
            }
            DeployServer server = serverRepository.selectById(item.getServerId());
            if (server == null) {
                throw new IllegalArgumentException("Deploy server not found: " + item.getServerId());
            }
            DeployServiceEnv row = new DeployServiceEnv();
            row.setServiceId(req.getServiceId());
            row.setEnvId(item.getEnvId());
            row.setServerId(item.getServerId());
            // Tag and profile end up concatenated into docker commands and container env vars; validated
            // with the same charset rules as deploy tasks, rejected at submission rather than failing
            // halfway through execution
            row.setTag(isBlank(item.getTag()) ? null : CommandValidator.checkedToken(item.getTag().trim(), "image tag"));
            row.setProfile(isBlank(item.getProfile()) ? null : CommandValidator.checkedToken(item.getProfile().trim(), "profile"));
            next.add(row);
        }
        LambdaQueryWrapper<DeployServiceEnv> oldWrapper = new LambdaQueryWrapper<>();
        oldWrapper.eq(DeployServiceEnv::getServiceId, req.getServiceId());
        serviceEnvRepository.delete(oldWrapper);
        for (DeployServiceEnv row : next) {
            row.setCreatedAt(LocalDateTime.now());
            row.setUpdatedAt(LocalDateTime.now());
            serviceEnvRepository.insert(row);
        }
        auditService.record("service_env_save", "service", req.getServiceId(), "Service env config",
                "serviceId=" + req.getServiceId() + " covers " + next.size() + " env(s)");
        log.info("Saved service env config serviceId={} items={} by={}", req.getServiceId(), next.size(), operator());
    }

    // ==================== Internal helpers ====================

    private DeployEnv mustGet(Long id) {
        DeployEnv env = envRepository.selectById(id);
        if (env == null) {
            throw new IllegalArgumentException("Env not found: " + id);
        }
        return env;
    }

    private Map<Long, DeployEnv> envMap() {
        return envRepository.selectList(null).stream()
                .collect(Collectors.toMap(DeployEnv::getId, Function.identity()));
    }

    /** Lazy unfreeze after freeze_until expires (query path auto-corrects, avoiding an extra scheduled job) */
    private DeployEnv lazyUnfreeze(DeployEnv env) {
        if (env.getFrozen() != null && env.getFrozen() == 1
                && env.getFreezeUntil() != null && env.getFreezeUntil().isBefore(LocalDateTime.now())) {
            env.setFrozen(0);
            env.setFreezeUntil(null);
            env.setUpdatedAt(LocalDateTime.now());
            envRepository.updateById(env);
            log.info("Env freeze expired, auto-unfrozen id={} code={}", env.getId(), env.getCode());
        }
        return env;
    }

    private static EnvResp toResp(DeployEnv env) {
        return EnvResp.builder()
                .id(env.getId())
                .code(env.getCode())
                .name(env.getName())
                .sortOrder(env.getSortOrder())
                .promoteFrom(env.getPromoteFrom())
                .requireApproval(env.getRequireApproval())
                .windowEnabled(env.getWindowEnabled())
                .windowStart(env.getWindowStart() == null ? null : env.getWindowStart().toString())
                .windowEnd(env.getWindowEnd() == null ? null : env.getWindowEnd().toString())
                .windowDays(env.getWindowDays())
                .frozen(env.getFrozen())
                .frozenReason(env.getFrozenReason())
                .freezeUntil(env.getFreezeUntil() == null ? null : env.getFreezeUntil().format(FMT))
                .status(env.getStatus())
                .createdAt(env.getCreatedAt() == null ? null : env.getCreatedAt().format(FMT))
                .updatedAt(env.getUpdatedAt() == null ? null : env.getUpdatedAt().format(FMT))
                .build();
    }

    private static LocalTime parseTime(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        // Accepts both HH:mm and HH:mm:ss
        String[] parts = value.trim().split(":");
        int hour = Integer.parseInt(parts[0]);
        int minute = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
        int second = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
        return LocalTime.of(hour, minute, second);
    }

    private static String fmtTime(LocalTime time) {
        return time == null ? "-" : time.toString();
    }

    private static LocalDateTime toTime(Long epochMillis) {
        return epochMillis == null ? null
                : Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

    private static int safeOrder(DeployEnv env) {
        return env.getSortOrder() == null ? 0 : env.getSortOrder();
    }

    private static boolean isBlank(String value) {
        return value == null || value.isBlank();
    }

    private String operator() {
        String account = UserContext.getAccount();
        return account == null || account.isBlank() ? "system" : account;
    }
}
