package com.dockyard.server.module.service.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.core.conditions.update.LambdaUpdateWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.PageUtils;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.module.credential.service.CredentialManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.user.service.PermissionService;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.DeployFileDef;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import com.dockyard.server.domain.dto.req.ServiceBatchStatusReq;
import com.dockyard.server.domain.dto.req.ServiceListReq;
import com.dockyard.server.domain.dto.req.ServiceSaveReq;
import com.dockyard.server.domain.dto.resp.ServiceResp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Deployable service catalog management (generic onboarding)
 */
@Slf4j
@Service
public class DeployServiceManager {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Mask placeholder: same convention as notification channels — responses end secrets with it, and on save
     * that marks "the user did not change it", so the stored original is inherited
     */
    private static final String SECRET_MASK = "******";

    /**
     * Step type -&gt; secret config key: same fields {@link #encryptSensitiveFields} encrypts; legacy rows stored
     * before encryption (plaintext in DB) must be masked in responses too
     */
    private static final Map<String, String> STEP_SECRET_KEYS = Map.of(
            "git_checkout", "token",
            "docker_login", "password");

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Autowired
    private DeployServiceRepository deployServiceRepository;

    @Autowired
    private CredentialCipher credentialCipher;

    @Autowired
    private CredentialManager credentialManager;

    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.dockyard.server.module.deploy.engine.DeployCronScheduler cronScheduler;

    @Autowired
    private AuditService auditService;

    @Autowired
    private com.dockyard.server.module.server.service.DeployServerManager deployServerManager;

    @Autowired
    private com.dockyard.server.module.deploy.service.NotifyChannelManager notifyChannelManager;

    @Autowired
    private PermissionService permissionService;

    /**
     * Paged query
     */
    public PageInfo<ServiceResp> getList(ServiceListReq req) {
        LambdaQueryWrapper<DeployService> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(req.getName())) {
            wrapper.like(DeployService::getName, req.getName());
        }
        if (StringUtils.hasText(req.getServiceType())) {
            String serviceType = normalizeServiceType(req.getServiceType());
            if ("infra".equals(serviceType)) {
                // Legacy-data compatibility: middleware and infra are treated as the same type
                wrapper.and(w -> w.eq(DeployService::getServiceType, "infra")
                        .or().eq(DeployService::getServiceType, "middleware"));
            } else {
                wrapper.eq(DeployService::getServiceType, serviceType);
            }
        }
        if (req.getStatus() != null) {
            wrapper.eq(DeployService::getStatus, req.getStatus());
        }
        wrapper.orderByAsc(DeployService::getSortOrder);

        Page<DeployService> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<DeployService> resultPage = deployServiceRepository.selectPage(page, wrapper);

        return PageUtils.of(resultPage, this::convertToResp);
    }

    /**
     * Enabled services (deploy-center dropdown)
     */
    public List<ServiceResp> listEnabled() {
        return deployServiceRepository.findEnabled().stream()
                .map(this::convertToResp)
                .toList();
    }

    /**
     * Create/update
     */
    public ServiceResp save(ServiceSaveReq req) {
        req.validateScriptCommands();
        req.validateVariables();
        req.validateDeployFiles();
        req.validateCron();
        if ((req.getWebhookEnabled() != null && req.getWebhookEnabled() == 1
                || req.getCronEnabled() != null && req.getCronEnabled() == 1)
                && req.getDefaultServerId() == null) {
            throw new IllegalArgumentException("A default deploy server is required when Webhook/scheduled builds are enabled");
        }
        // Build-machine validity: exists, enabled, and build-purposed (builder/both)
        if (req.getBuildServerId() != null && !deployServerManager.isBuildable(req.getBuildServerId())) {
            throw new IllegalArgumentException("Build machine not found, disabled, or not build-purposed");
        }
        // Default deploy-target validity: webhook/scheduled tasks dispatch straight to it, a dangling ID would
        // only blow up at execution time
        if (req.getDefaultServerId() != null && !deployServerManager.isTargetable(req.getDefaultServerId())) {
            throw new IllegalArgumentException("Default deploy server not found, disabled, or not deploy-target-purposed");
        }
        // Mask inheritance must run before step validation and serialization: responses hand the front end the
        // mask, and submitting it back as-is must never store the placeholder as the real secret
        if (req.getId() != null) {
            inheritMaskedStepSecrets(req.getPipelineSteps(), deployServiceRepository.selectById(req.getId()));
        }
        List<PipelineStepDef> pipelineSteps = validatePipelineSteps(req.getPipelineSteps());
        // Notification-channel validity: selected global channels must exist (disabled included; disabling only
        // stops delivery, not selection)
        if (req.getNotifyChannelIds() != null) {
            for (Long channelId : req.getNotifyChannelIds()) {
                notifyChannelManager.getById(channelId);
            }
        }

        DeployService service;
        Integer priorApprovalRequired = null;
        if (req.getId() != null) {
            service = deployServiceRepository.selectById(req.getId());
            if (service == null) {
                throw new IllegalArgumentException("Service not found");
            }
            DeployService sameName = deployServiceRepository.findByName(req.getName());
            if (sameName != null && !sameName.getId().equals(req.getId())) {
                throw new IllegalArgumentException("Service identifier already exists: " + req.getName());
            }
            priorApprovalRequired = service.getApprovalRequired();
        } else {
            if (deployServiceRepository.findByName(req.getName()) != null) {
                throw new IllegalArgumentException("Service identifier already exists: " + req.getName());
            }
            service = new DeployService();
        }

        service.setName(req.getName());
        service.setDisplayName(StringUtils.hasText(req.getDisplayName()) ? req.getDisplayName() : req.getName());
        service.setDeployType(req.getDeployType());
        service.setServiceType(normalizeServiceType(req.getServiceType()));
        service.setDeployDir(StringUtils.hasText(req.getDeployDir()) ? req.getDeployDir().trim() : null);
        // Health-check URL/timeout/interval are legacy fields: only used to synthesize a health_check step when
        // the service has no pipeline steps; the UI has moved into step config (the front end no longer submits
        // them), so existing values are preserved when the request omits them instead of being wiped by an unrelated save
        if (req.getHealthCheckUrl() != null) {
            service.setHealthCheckUrl(StringUtils.hasText(req.getHealthCheckUrl())
                    ? req.getHealthCheckUrl().trim() : null);
        }
        if (req.getHealthTimeoutSeconds() != null) {
            service.setHealthTimeoutSeconds(req.getHealthTimeoutSeconds());
        }
        if (req.getHealthIntervalSeconds() != null) {
            service.setHealthIntervalSeconds(req.getHealthIntervalSeconds());
        }
        service.setDefaultTag(req.getDefaultTag());
        service.setTagEnvKey(req.getTagEnvKey());
        service.setScriptCommands(req.getScriptCommands());
        service.setPipelineSteps(serializePipelineSteps(pipelineSteps));
        service.setVariables(serializeVariables(req.getVariables()));
        service.setDeployFiles(serializeDeployFiles(req.getDeployFiles()));
        service.setDefaultServerId(req.getDefaultServerId());
        service.setBuildServerId(req.getBuildServerId());
        // webhookToken is auto-generated on first save (kept afterwards, unaffected by other config changes)
        if (!StringUtils.hasText(service.getWebhookToken())) {
            service.setWebhookToken(java.util.UUID.randomUUID().toString().replace("-", ""));
        }
        service.setWebhookBranch(StringUtils.hasText(req.getWebhookBranch()) ? req.getWebhookBranch().trim() : null);
        service.setWebhookEnabled(req.getWebhookEnabled() == null ? 0 : req.getWebhookEnabled());
        service.setCronExpression(StringUtils.hasText(req.getCronExpression()) ? req.getCronExpression().trim() : null);
        service.setCronEnabled(req.getCronEnabled() == null ? 0 : req.getCronEnabled());
        service.setNotifySuccess(req.getNotifySuccess() == null ? 0 : req.getNotifySuccess());
        service.setNotifyChannelIds(serializeChannelIds(req.getNotifyChannelIds()));
        service.setApprovalRequired(approvalRequired(req, priorApprovalRequired));
        service.setCleanWorkspace(req.getCleanWorkspace() == null ? 0 : req.getCleanWorkspace());
        service.setAutoRollback(req.getAutoRollback() == null ? 0 : req.getAutoRollback());
        service.setSortOrder(req.getSortOrder());
        service.setRemark(req.getRemark());
        service.setStatus(req.getStatus());

        if (service.getId() == null) {
            deployServiceRepository.insert(service);
        } else {
            deployServiceRepository.updateById(service);
            writeNullableColumns(service);
        }
        refreshCron(service);
        auditService.record("service_save", "service", service.getId(), service.getName(),
                (service.getId() == null ? "Created" : "Updated") + " service, deploy type=" + service.getDeployType());
        log.info("Saved service config: {} ({})", service.getName(), service.getDeployType());
        return convertToResp(service);
    }

    /**
     * Resolves the approval toggle. Turning an already-enabled approval off is equivalent to letting every
     * future publish of this service straight through, so it requires the same permission as "execute approval"
     * — someone with only service:edit must not be able to dismantle this gate
     */
    private Integer approvalRequired(ServiceSaveReq req, Integer priorApprovalRequired) {
        int value = req.getApprovalRequired() == null ? 0 : req.getApprovalRequired();
        if (value == 1 || priorApprovalRequired == null || priorApprovalRequired != 1) {
            return value;
        }
        PermissionService.AuthInfo operator = permissionService.resolve(UserContext.getUserId());
        if (!operator.hasPermission(Permissions.DEPLOY_APPROVE)) {
            throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                    "Disabling publish approval for this service requires the approval permission ("
                            + Permissions.DEPLOY_APPROVE + ")");
        }
        return value;
    }

    /**
     * Persists nullable columns explicitly. MyBatis-Plus's non-null update strategy skips null fields, so when
     * the UI "clears" one of these columns (no deploy target selected, branch filter deleted, remark wiped) and
     * the form is submitted, the old value stays untouched in the DB — a leftover webhook branch filter keeps
     * triggering deploys under a deleted rule, which is worse than a stale display
     */
    private void writeNullableColumns(DeployService service) {
        LambdaUpdateWrapper<DeployService> wrapper = new LambdaUpdateWrapper<>();
        wrapper.eq(DeployService::getId, service.getId())
               .set(DeployService::getDeployDir, service.getDeployDir())
               .set(DeployService::getTagEnvKey, service.getTagEnvKey())
               .set(DeployService::getScriptCommands, service.getScriptCommands())
               .set(DeployService::getDefaultServerId, service.getDefaultServerId())
               .set(DeployService::getBuildServerId, service.getBuildServerId())
               .set(DeployService::getWebhookBranch, service.getWebhookBranch())
               .set(DeployService::getCronExpression, service.getCronExpression())
               .set(DeployService::getRemark, service.getRemark());
        deployServiceRepository.update(null, wrapper);
    }

    /**
     * Copies a service (auto-dedupes the new name; the copy starts disabled with webhook/scheduled triggers off
     * and a fresh token)
     */
    public ServiceResp copy(Long id) {
        DeployService source = requireService(id);
        DeployService copy = new DeployService();
        String baseName = source.getName() + "-copy";
        String name = baseName;
        int seq = 2;
        while (deployServiceRepository.findByName(name) != null) {
            name = baseName + seq++;
        }
        copy.setName(name);
        copy.setDisplayName(StringUtils.hasText(source.getDisplayName())
                ? source.getDisplayName() + " (copy)" : name);
        copy.setDeployType(source.getDeployType());
        copy.setServiceType(normalizeServiceType(source.getServiceType()));
        copy.setDeployDir(source.getDeployDir());
        copy.setPipelineSteps(source.getPipelineSteps());
        copy.setVariables(source.getVariables());
        copy.setDeployFiles(source.getDeployFiles());
        copy.setBuildServerId(source.getBuildServerId());
        copy.setHealthCheckUrl(source.getHealthCheckUrl());
        copy.setHealthTimeoutSeconds(source.getHealthTimeoutSeconds());
        copy.setHealthIntervalSeconds(source.getHealthIntervalSeconds());
        copy.setDefaultTag(source.getDefaultTag());
        copy.setTagEnvKey(source.getTagEnvKey());
        copy.setScriptCommands(source.getScriptCommands());
        copy.setNotifySuccess(source.getNotifySuccess());
        copy.setNotifyChannelIds(source.getNotifyChannelIds());
        copy.setApprovalRequired(source.getApprovalRequired());
        copy.setCleanWorkspace(source.getCleanWorkspace());
        copy.setAutoRollback(source.getAutoRollback());
        copy.setSortOrder(source.getSortOrder());
        copy.setRemark(source.getRemark());
        // The copy starts disabled with auto-triggers off; enable it after the config is reviewed
        copy.setWebhookToken(java.util.UUID.randomUUID().toString().replace("-", ""));
        copy.setWebhookEnabled(0);
        copy.setCronEnabled(0);
        copy.setStatus(0);
        deployServiceRepository.insert(copy);
        auditService.record("service_copy", "service", copy.getId(), copy.getName(),
                "Copied from service " + source.getName());
        log.info("Copied service: {} -> {}", source.getName(), copy.getName());
        return convertToResp(copy);
    }

    /**
     * Deletes a service
     */
    public void delete(Long id) {
        DeployService service = requireService(id);
        deployServiceRepository.deleteById(service.getId());
        if (cronScheduler != null) {
            cronScheduler.cancel(service.getId());
        }
        auditService.record("service_delete", "service", service.getId(), service.getName(), "Deleted service");
        log.info("Deleted service config: {}", service.getName());
    }

    /**
     * Batch enable/disable
     */
    public void batchStatus(ServiceBatchStatusReq req) {
        for (Long id : req.getIds()) {
            DeployService service = deployServiceRepository.selectById(id);
            if (service == null) {
                continue;
            }
            service.setStatus(req.getStatus());
            deployServiceRepository.updateById(service);
            refreshCron(service);
        }
        log.info("Batch-updated service status: ids={}, status={}", req.getIds(), req.getStatus());
    }

    /**
     * Regenerates the Webhook trigger token (the old URL becomes invalid immediately)
     * <p>
     * This endpoint returns plaintext: rotation is precisely about getting a new credential to paste into the
     * Git platform, and it is guarded by service:edit plus the audit log
     */
    public ServiceResp regenerateWebhookToken(Long id) {
        DeployService service = requireService(id);
        service.setWebhookToken(java.util.UUID.randomUUID().toString().replace("-", ""));
        deployServiceRepository.updateById(service);
        auditService.record("service_webhook_rotate", "service", service.getId(), service.getName(),
                "Rotated the Webhook trigger token; the old URL is invalid immediately");
        log.info("Regenerated Webhook token: {}", service.getName());
        return buildResp(service, true);
    }

    /**
     * Reads the raw Webhook trigger token (for editing/copying the callback URL): called only by the audited reveal endpoint
     */
    public String revealWebhookToken(Long id) {
        return requireService(id).getWebhookToken();
    }

    /**
     * Token masking: keeps the first 8 chars for recognition, replaces the rest with the placeholder (32 random
     * hex chars, the remaining 24 stay unguessable)
     */
    private String maskWebhookToken(String token) {
        if (!StringUtils.hasText(token)) {
            return token;
        }
        return token.substring(0, Math.min(8, token.length())) + SECRET_MASK;
    }

    /**
     * Normalizes the service type: legacy middleware maps to infra, everything else passes through
     */
    private String normalizeServiceType(String serviceType) {
        return "middleware".equals(serviceType) ? "infra" : serviceType;
    }

    /**
     * Refreshes the scheduled task (ignored when the scheduler is not ready, e.g. unit tests)
     */
    private void refreshCron(DeployService service) {
        if (cronScheduler != null) {
            cronScheduler.refresh(service);
        }
    }

    /**
     * Serializes the variable map to JSON for storage (an empty map is stored as null)
     */
    private String serializeVariables(Map<String, String> variables) {
        if (variables == null || variables.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(variables);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize the variable map", e);
        }
    }

    /**
     * Serializes the channel ID list to a comma-joined string; null does not update (keeps stored value), an
     * empty list stores an empty string so updateById can clear it
     */
    private String serializeChannelIds(List<Long> channelIds) {
        if (channelIds == null) {
            return null;
        }
        if (channelIds.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (Long id : channelIds) {
            if (sb.length() > 0) {
                sb.append(',');
            }
            sb.append(id);
        }
        return sb.toString();
    }

    /**
     * Serializes deploy files to JSON for storage (an empty list is stored as null)
     */
    private String serializeDeployFiles(List<DeployFileDef> files) {
        if (files == null || files.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(files);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize deploy files", e);
        }
    }

    /**
     * Deserializes stored JSON into deploy files (degrades to null on parse failure, keeping the list page usable)
     */
    private List<DeployFileDef> deserializeDeployFiles(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<DeployFileDef>>() { });
        } catch (Exception e) {
            log.warn("Failed to parse deploy-file config; returning null", e);
            return null;
        }
    }

    /**
     * Validates pipeline step definitions (type whitelist + per-type required fields + credential reference existence)
     */
    private List<PipelineStepDef> validatePipelineSteps(List<PipelineStepDef> steps) {
        if (steps == null || steps.isEmpty()) {
            return List.of();
        }
        for (PipelineStepDef step : steps) {
            step.validate();
            // Credential-store reference validity (prevents a dangling reference at execution time after saving)
            Object credential = step.getConfig() == null ? null : step.getConfig().get("credential");
            if (credential instanceof String name && !name.isBlank()
                    && !credentialManager.existsEnabled(name)) {
                throw new IllegalArgumentException("Credential referenced by step [" + step.getName()
                        + "] not found or disabled: " + name);
            }
        }
        return steps;
    }

    /**
     * Serializes step definitions to JSON for storage (an empty list is stored as null);
     * sensitive fields (git_checkout.token, docker_login.password) are encrypted first as {@code enc:}-prefixed ciphertext
     */
    private String serializePipelineSteps(List<PipelineStepDef> steps) {
        if (steps == null || steps.isEmpty()) {
            return null;
        }
        try {
            List<PipelineStepDef> encrypted = new ArrayList<>(steps.size());
            for (PipelineStepDef step : steps) {
                encrypted.add(encryptSensitiveFields(step));
            }
            return objectMapper.writeValueAsString(encrypted);
        } catch (Exception e) {
            throw new IllegalStateException("Failed to serialize pipeline steps", e);
        }
    }

    /**
     * Encrypts sensitive fields in step config (already-encrypted or blank values pass through unchanged)
     */
    private PipelineStepDef encryptSensitiveFields(PipelineStepDef step) {
        if (step.getConfig() == null) {
            return step;
        }
        String secretKey = switch (step.getType()) {
            case "git_checkout" -> "token";
            case "docker_login" -> "password";
            default -> null;
        };
        if (secretKey == null) {
            return step;
        }
        Map<String, Object> config = new HashMap<>(step.getConfig());
        Object value = config.get(secretKey);
        if (value instanceof String secret && !secret.isBlank()
                && !secret.startsWith(com.dockyard.server.module.deploy.step.StepVariableResolver.ENC_PREFIX)) {
            config.put(secretKey,
                    com.dockyard.server.module.deploy.step.StepVariableResolver.ENC_PREFIX
                            + credentialCipher.encrypt(secret));
        }
        PipelineStepDef encrypted = new PipelineStepDef();
        encrypted.setType(step.getType());
        encrypted.setName(step.getName());
        encrypted.setConfig(config);
        return encrypted;
    }

    private DeployService requireService(Long id) {
        DeployService service = deployServiceRepository.selectById(id);
        if (service == null) {
            throw new IllegalArgumentException("Service not found");
        }
        return service;
    }

    private ServiceResp convertToResp(DeployService service) {
        return buildResp(service, false);
    }

    /**
     * Assembles the service response
     *
     * @param revealWebhookToken when true the raw Webhook token is filled in; only the two audited endpoints
     *                           (token rotation and reveal) may do so — list/detail/save always mask, because the
     *                           token is the bearer credential that triggers deploys without login, and holding it
     *                           bypasses the entire permission system
     */
    private ServiceResp buildResp(DeployService service, boolean revealWebhookToken) {
        return ServiceResp.builder()
                .id(service.getId())
                .name(service.getName())
                .displayName(service.getDisplayName())
                .deployType(service.getDeployType())
                .serviceType(service.getServiceType())
                .deployDir(service.getDeployDir())
                .healthCheckUrl(service.getHealthCheckUrl())
                .healthTimeoutSeconds(service.getHealthTimeoutSeconds())
                .healthIntervalSeconds(service.getHealthIntervalSeconds())
                .defaultTag(service.getDefaultTag())
                .tagEnvKey(service.getTagEnvKey())
                .scriptCommands(service.getScriptCommands())
                .pipelineSteps(deserializePipelineSteps(service.getPipelineSteps()))
                .variables(deserializeVariables(service.getVariables()))
                .deployFiles(deserializeDeployFiles(service.getDeployFiles()))
                .defaultServerId(service.getDefaultServerId())
                .buildServerId(service.getBuildServerId())
                .webhookToken(revealWebhookToken
                        ? service.getWebhookToken() : maskWebhookToken(service.getWebhookToken()))
                .webhookBranch(service.getWebhookBranch())
                .webhookEnabled(service.getWebhookEnabled())
                .cronExpression(service.getCronExpression())
                .cronEnabled(service.getCronEnabled())
                .notifySuccess(service.getNotifySuccess())
                .notifyChannelIds(notifyChannelManager.parseChannelIds(service.getNotifyChannelIds()))
                .approvalRequired(service.getApprovalRequired())
                .cleanWorkspace(service.getCleanWorkspace())
                .autoRollback(service.getAutoRollback())
                .sortOrder(service.getSortOrder())
                .remark(service.getRemark())
                .status(service.getStatus())
                .createdAt(service.getCreatedAt() == null ? null : service.getCreatedAt().format(FORMATTER))
                .updatedAt(service.getUpdatedAt() == null ? null : service.getUpdatedAt().format(FORMATTER))
                .build();
    }

    /**
     * Deserializes stored JSON into step definitions (degrades to null on parse failure, keeping the list page usable)
     */
    private List<PipelineStepDef> deserializePipelineSteps(String json) {
        List<PipelineStepDef> steps = readSteps(json);
        if (steps != null) {
            steps.forEach(this::maskStepSecret);
        }
        return steps;
    }

    /**
     * Reads step config as-is (no masking); used only by save-time mask inheritance and the execution side
     */
    private List<PipelineStepDef> readSteps(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<List<PipelineStepDef>>() { });
        } catch (Exception e) {
            log.warn("Failed to parse pipeline step config; returning null", e);
            return null;
        }
    }

    /**
     * Masks step secret fields in outgoing responses.
     * <p>
     * Newly written rows store {@code enc:}-prefixed ciphertext (undecryptable without the master key, safe to
     * emit, and round-tripped as-is for edit inheritance), but rows stored before that feature shipped are still
     * plaintext — any account with service:view could read the service once and walk away with the Git token /
     * registry password
     */
    private void maskStepSecret(PipelineStepDef step) {
        String secretKey = step.getType() == null ? null : STEP_SECRET_KEYS.get(step.getType());
        if (secretKey == null || step.getConfig() == null) {
            return;
        }
        Object value = step.getConfig().get(secretKey);
        if (value instanceof String text && !text.isBlank()
                && !text.startsWith(com.dockyard.server.module.deploy.step.StepVariableResolver.ENC_PREFIX)) {
            step.getConfig().put(secretKey, text.substring(0, Math.min(4, text.length())) + SECRET_MASK);
        }
    }

    /**
     * Mask inheritance: when the front end submits the response's mask back as-is, the stored real value is
     * inherited; the placeholder must never be stored as the secret.
     * <p>
     * Inheritance matches on the same index, same type, and same secret key (steps inserted/reordered will not
     * match); on mismatch the user is asked to re-enter — better one retype than persisting ****** as a Git token
     */
    private void inheritMaskedStepSecrets(List<PipelineStepDef> submitted, DeployService stored) {
        if (submitted == null || submitted.isEmpty() || stored == null) {
            return;
        }
        List<PipelineStepDef> storedSteps = readSteps(stored.getPipelineSteps());
        for (int i = 0; i < submitted.size(); i++) {
            PipelineStepDef step = submitted.get(i);
            String secretKey = step.getType() == null ? null : STEP_SECRET_KEYS.get(step.getType());
            if (secretKey == null || step.getConfig() == null) {
                continue;
            }
            Object value = step.getConfig().get(secretKey);
            if (!(value instanceof String text) || !text.contains(SECRET_MASK)) {
                continue;
            }
            String previous = null;
            if (storedSteps != null && i < storedSteps.size()
                    && step.getType().equals(storedSteps.get(i).getType())
                    && storedSteps.get(i).getConfig() != null) {
                Object raw = storedSteps.get(i).getConfig().get(secretKey);
                previous = raw instanceof String s ? s : null;
            }
            if (previous == null || previous.isBlank()) {
                throw new JenkinsBizException(JenkinsErrorCode.VALIDATION_FAILED,
                        "The secret of step [" + step.getName() + "] is still the masked placeholder; re-enter the real value");
            }
            step.getConfig().put(secretKey, previous);
        }
    }

    /**
     * Deserializes stored JSON into the variable map (degrades to empty on parse failure, keeping the list page usable)
     */
    private Map<String, String> deserializeVariables(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        try {
            return objectMapper.readValue(json, new TypeReference<Map<String, String>>() { });
        } catch (Exception e) {
            log.warn("Failed to parse service variable map; returning null", e);
            return null;
        }
    }
}
