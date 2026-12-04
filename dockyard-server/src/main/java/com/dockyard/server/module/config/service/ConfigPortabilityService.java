package com.dockyard.server.module.config.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.module.credential.repository.DeployCredentialRepository;
import com.dockyard.server.module.credential.service.CredentialManager;
import com.dockyard.server.module.deploy.step.StepVariableResolver;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.service.service.DeployServiceManager;
import com.dockyard.server.module.toolchain.repository.DeployToolchainRepository;
import com.dockyard.server.domain.entity.DeployCredential;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployToolchain;
import com.dockyard.server.domain.dto.req.ConfigImportReq;
import com.dockyard.server.domain.dto.req.CredentialSaveReq;
import com.dockyard.server.domain.dto.req.DeployFileDef;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import com.dockyard.server.domain.dto.req.ServerSaveReq;
import com.dockyard.server.domain.dto.req.ServiceSaveReq;
import com.dockyard.server.domain.dto.req.ToolchainSaveReq;
import com.dockyard.server.domain.dto.resp.ConfigBundle;
import com.dockyard.server.domain.dto.resp.ConfigImportResult;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.support.CronExpression;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Config import/export (P2-4): cross-environment migration of services/servers/toolchains/credentials.
 * <p>
 * Export is sanitized (no key ciphertext), import is idempotent (same-name entries follow the
 * skip/overwrite strategy), machine references are re-resolved by name.
 * <p>
 * Import assembles normal write-path request objects per entry; field constraints are defined only in
 * the request DTOs and managers, and import never bypasses them. Entries failing validation are skipped
 * into {@link ConfigImportResult#getErrors()} without invalidating the rest of the batch.
 */
@Slf4j
@Service
public class ConfigPortabilityService {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * Stored JSON and legacy bundles may carry deprecated fields; only keys the current model knows are read
     */
    private final ObjectMapper objectMapper = new ObjectMapper()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES);

    @Autowired
    private DeployServerRepository serverRepository;
    @Autowired
    private DeployServiceRepository serviceRepository;
    @Autowired
    private DeployToolchainRepository toolchainRepository;
    @Autowired
    private DeployCredentialRepository credentialRepository;
    @Autowired
    private AuditService auditService;

    @Autowired
    private DeployServerManager deployServerManager;
    @Autowired
    private DeployServiceManager deployServiceManager;
    @Autowired
    private CredentialManager credentialManager;

    /**
     * Import requests bypass the controller's @Valid, so the same annotation constraints are run here
     * explicitly (the constraint source is still the request DTO itself)
     */
    @Autowired
    private Validator validator;

    // ==================== Export ====================

    /**
     * Exports the full config (sanitized)
     */
    public ConfigBundle export() {
        ConfigBundle bundle = new ConfigBundle();
        bundle.setVersion(1);
        bundle.setExportedAt(LocalDateTime.now().format(FORMATTER));

        List<DeployServer> servers = serverRepository.selectList(null);
        Map<Long, String> serverNames = new HashMap<>();
        List<ConfigBundle.ServerNode> serverNodes = new ArrayList<>();
        for (DeployServer server : servers) {
            serverNames.put(server.getId(), server.getName());
            serverNodes.add(toServerNode(server));
        }
        bundle.setServers(serverNodes);

        List<ConfigBundle.ServiceNode> serviceNodes = new ArrayList<>();
        for (DeployService service : serviceRepository.selectList(null)) {
            serviceNodes.add(toServiceNode(service, serverNames));
        }
        bundle.setServices(serviceNodes);

        List<ConfigBundle.ToolchainNode> toolchainNodes = new ArrayList<>();
        for (DeployToolchain toolchain : toolchainRepository.selectList(null)) {
            toolchainNodes.add(toToolchainNode(toolchain, serverNames));
        }
        bundle.setToolchains(toolchainNodes);

        List<ConfigBundle.CredentialNode> credentialNodes = new ArrayList<>();
        for (DeployCredential credential : credentialRepository.selectList(null)) {
            credentialNodes.add(toCredentialNode(credential));
        }
        bundle.setCredentials(credentialNodes);

        auditService.record("config_export", "config", null, "bundle",
                "Exported config: servers=" + serverNodes.size() + ", services=" + serviceNodes.size()
                        + ", toolchains=" + toolchainNodes.size() + ", credentials=" + credentialNodes.size());
        log.info("Exported config bundle: servers={} services={} toolchains={} credentials={}",
                serverNodes.size(), serviceNodes.size(), toolchainNodes.size(), credentialNodes.size());
        return bundle;
    }

    private ConfigBundle.ServerNode toServerNode(DeployServer server) {
        ConfigBundle.ServerNode node = new ConfigBundle.ServerNode();
        node.setName(server.getName());
        node.setHost(server.getHost());
        node.setSshPort(server.getSshPort());
        node.setSshUser(server.getSshUser());
        node.setAuthType(server.getAuthType());
        node.setRole(server.getRole());
        // git_proxy may carry proxy credentials (http://user:pass@host); bundles never carry secrets,
        // so export the address only and drop any userinfo (re-entered on the target install if needed)
        node.setGitProxy(stripProxyCredentials(server.getGitProxy()));
        node.setRemark(server.getRemark());
        node.setStatus(server.getStatus());
        // Deliberately not exporting credential (SSH password/private-key ciphertext)
        return node;
    }

    /** Drops the {@code user:pass@} userinfo from a proxy URL, leaving scheme://host:port */
    private String stripProxyCredentials(String proxy) {
        if (!StringUtils.hasText(proxy)) {
            return proxy;
        }
        return proxy.replaceAll("://[^@/]+@", "://");
    }

    private ConfigBundle.ServiceNode toServiceNode(DeployService service, Map<Long, String> serverNames) {
        ConfigBundle.ServiceNode node = new ConfigBundle.ServiceNode();
        node.setName(service.getName());
        node.setDisplayName(service.getDisplayName());
        node.setDeployType(service.getDeployType());
        node.setServiceType(service.getServiceType());
        node.setDeployDir(service.getDeployDir());
        node.setDefaultTag(service.getDefaultTag());
        node.setTagEnvKey(service.getTagEnvKey());
        node.setScriptCommands(service.getScriptCommands());
        node.setPipelineSteps(stripStepSecrets(
                readJson(service.getPipelineSteps(), new TypeReference<List<PipelineStepDef>>() { })));
        node.setVariables(readJson(service.getVariables(), new TypeReference<Map<String, String>>() { }));
        node.setDeployFiles(readJson(service.getDeployFiles(), new TypeReference<List<DeployFileDef>>() { }));
        node.setDefaultServerName(serverNames.get(service.getDefaultServerId()));
        node.setBuildServerName(serverNames.get(service.getBuildServerId()));
        node.setWebhookBranch(service.getWebhookBranch());
        node.setWebhookEnabled(service.getWebhookEnabled());
        node.setCronExpression(service.getCronExpression());
        node.setCronEnabled(service.getCronEnabled());
        node.setNotifySuccess(service.getNotifySuccess());
        node.setApprovalRequired(service.getApprovalRequired());
        node.setCleanWorkspace(service.getCleanWorkspace());
        node.setAutoRollback(service.getAutoRollback());
        node.setSortOrder(service.getSortOrder());
        node.setRemark(service.getRemark());
        node.setStatus(service.getStatus());
        // Deliberately not exporting webhookToken (regenerated on import to avoid cross-env token leakage)
        return node;
    }

    private ConfigBundle.ToolchainNode toToolchainNode(DeployToolchain toolchain, Map<Long, String> serverNames) {
        ConfigBundle.ToolchainNode node = new ConfigBundle.ToolchainNode();
        node.setName(toolchain.getName());
        node.setType(toolchain.getType());
        node.setServerName(serverNames.get(toolchain.getServerId()));
        node.setHomePath(toolchain.getHomePath());
        node.setVersion(toolchain.getVersion());
        node.setRemark(toolchain.getRemark());
        node.setStatus(toolchain.getStatus());
        return node;
    }

    private ConfigBundle.CredentialNode toCredentialNode(DeployCredential credential) {
        ConfigBundle.CredentialNode node = new ConfigBundle.CredentialNode();
        node.setName(credential.getName());
        node.setType(credential.getType());
        node.setUsername(credential.getUsername());
        node.setRemark(credential.getRemark());
        node.setStatus(credential.getStatus());
        // Deliberately not exporting secret (ciphertext)
        return node;
    }

    // ==================== Import ====================

    /**
     * Imports the config (idempotent; dryRun only counts and validates without persisting)
     */
    @Transactional(rollbackFor = Exception.class)
    public ConfigImportResult importBundle(ConfigImportReq req) {
        ConfigBundle bundle = req.getBundle();
        if (bundle == null) {
            throw new IllegalArgumentException("The import bundle must not be empty");
        }
        boolean dryRun = Boolean.TRUE.equals(req.getDryRun());
        boolean overwrite = "overwrite".equalsIgnoreCase(req.getConflictStrategy());
        ConfigImportResult result = new ConfigImportResult();
        result.setDryRun(dryRun);

        Map<String, Long> serverNameToId = new HashMap<>();
        importServers(bundle.getServers(), overwrite, dryRun, result, serverNameToId);
        // Credentials before services: service step validation resolves credential references by name,
        // so same-bundle credentials must be persisted first
        importCredentials(bundle.getCredentials(), overwrite, dryRun, result);
        importToolchains(bundle.getToolchains(), overwrite, dryRun, result, serverNameToId);
        importServices(bundle.getServices(), overwrite, dryRun, result, serverNameToId);

        // Dry-run previews are audited too: they read the full config out of the system boundary, matching
        // the original HTTP-layer annotation instrumentation; deduplicated and recorded only here, failures
        // are backfilled by the @AuditLog(failureOnly = true) aspect
        auditService.record("config_import", "config", null, "bundle",
                (dryRun ? "Imported config preview (dryRun): " : "Imported config (overwrite=" + overwrite + "): ")
                        + "servers+" + result.getServers().getCreated()
                        + " services+" + result.getServices().getCreated()
                        + " toolchains+" + result.getToolchains().getCreated()
                        + " credentials+" + result.getCredentials().getCreated()
                        + " validation failures " + result.getErrors().size());
        log.info("Config import finished{}: {}", dryRun ? " (dry run)" : "", result);
        return result;
    }

    private void importServers(List<ConfigBundle.ServerNode> nodes, boolean overwrite, boolean dryRun,
                               ConfigImportResult result, Map<String, Long> serverNameToId) {
        for (ConfigBundle.ServerNode node : safe(nodes)) {
            if (!StringUtils.hasText(node.getName())) {
                result.getWarnings().add("Skipped a server node without a name");
                continue;
            }
            DeployServer existing = serverRepository.findByName(node.getName());
            if (existing != null) {
                serverNameToId.put(existing.getName(), existing.getId());
            }
            try {
                ServerSaveReq saveReq = toServerSaveReq(node);
                validateRequest(saveReq);
                if (existing == null) {
                    result.getServers().setCreated(result.getServers().getCreated() + 1);
                    if (!dryRun) {
                        DeployServer server = skeletonServer(saveReq);
                        serverRepository.insert(server);
                        serverNameToId.put(server.getName(), server.getId());
                    }
                } else if (overwrite) {
                    result.getServers().setUpdated(result.getServers().getUpdated() + 1);
                    if (!dryRun) {
                        saveReq.setId(existing.getId());
                        // Bundles never carry an env assignment (environment ids are local to one install),
                        // so this field is "not described by the bundle" rather than "cleared". The manager now
                        // writes envId unconditionally (that is what makes "unassign" persist from the UI), so
                        // re-stating it here is what keeps an import from dropping the machine out of its group
                        saveReq.setEnvId(existing.getEnvId());
                        deployServerManager.save(saveReq);
                    }
                } else {
                    result.getServers().setSkipped(result.getServers().getSkipped() + 1);
                }
            } catch (Exception e) {
                recordFailure(result, result.getServers(), "server", node.getName(), e);
            }
        }
        if (!dryRun) {
            result.getWarnings().add("Server SSH credentials were not imported; re-enter the password/private key on the server management page");
        }
    }

    /**
     * Bundles carry no SSH credentials by convention while the manager requires one on create, so new
     * entries land as skeletons only (credentials are re-entered after import, see warnings); overwriting
     * an existing server goes through {@link DeployServerManager#save(ServerSaveReq)}, which keeps the
     * credential and platform-host built-in fields
     */
    private DeployServer skeletonServer(ServerSaveReq req) {
        DeployServer server = new DeployServer();
        server.setName(req.getName());
        server.setHost(req.getHost());
        server.setSshPort(req.getSshPort());
        server.setSshUser(req.getSshUser());
        server.setAuthType(req.getAuthType());
        server.setRole(req.getRole());
        server.setGitProxy(req.getGitProxy());
        server.setRemark(req.getRemark());
        server.setStatus(req.getStatus());
        // credential is not written by import; left empty for re-entry
        return server;
    }

    private ServerSaveReq toServerSaveReq(ConfigBundle.ServerNode node) {
        ServerSaveReq saveReq = new ServerSaveReq();
        saveReq.setName(node.getName());
        saveReq.setHost(node.getHost());
        if (node.getSshPort() != null) {
            saveReq.setSshPort(node.getSshPort());
        }
        saveReq.setSshUser(node.getSshUser());
        saveReq.setAuthType(StringUtils.hasText(node.getAuthType()) ? node.getAuthType() : "password");
        saveReq.setRole(node.getRole());
        saveReq.setGitProxy(node.getGitProxy());
        saveReq.setRemark(node.getRemark());
        saveReq.setStatus(node.getStatus() == null ? 1 : node.getStatus());
        return saveReq;
    }

    private void importToolchains(List<ConfigBundle.ToolchainNode> nodes, boolean overwrite, boolean dryRun,
                                  ConfigImportResult result, Map<String, Long> serverNameToId) {
        for (ConfigBundle.ToolchainNode node : safe(nodes)) {
            if (!StringUtils.hasText(node.getName())) {
                result.getWarnings().add("Skipped a toolchain node without a name");
                continue;
            }
            DeployToolchain existing = toolchainRepository.findByName(node.getName());
            try {
                ToolchainSaveReq saveReq = toToolchainSaveReq(node, serverNameToId);
                validateRequest(saveReq);
                if (existing == null) {
                    result.getToolchains().setCreated(result.getToolchains().getCreated() + 1);
                    if (!dryRun) {
                        DeployToolchain toolchain = new DeployToolchain();
                        fillToolchain(toolchain, saveReq, node.getVersion());
                        toolchainRepository.insert(toolchain);
                    }
                } else if (overwrite) {
                    result.getToolchains().setUpdated(result.getToolchains().getUpdated() + 1);
                    if (!dryRun) {
                        fillToolchain(existing, saveReq, node.getVersion());
                        toolchainRepository.updateById(existing);
                    }
                } else {
                    result.getToolchains().setSkipped(result.getToolchains().getSkipped() + 1);
                }
            } catch (Exception e) {
                recordFailure(result, result.getToolchains(), "toolchain", node.getName(), e);
            }
        }
    }

    /**
     * Toolchain create/overwrite is written by this service directly: {@code ToolchainManager.save} probes
     * the install dir on its owning machine and backfills the version, yet a cross-env bundle usually
     * describes target machines not deployed yet — probing would fail the whole batch, so the version
     * from the bundle is kept as-is
     */
    private void fillToolchain(DeployToolchain toolchain, ToolchainSaveReq req, String exportedVersion) {
        toolchain.setName(req.getName());
        toolchain.setType(req.getType());
        toolchain.setServerId(req.getServerId());
        toolchain.setHomePath(req.getHomePath().trim());
        toolchain.setVersion(exportedVersion);
        toolchain.setRemark(req.getRemark());
        toolchain.setStatus(req.getStatus());
    }

    private ToolchainSaveReq toToolchainSaveReq(ConfigBundle.ToolchainNode node, Map<String, Long> serverNameToId) {
        ToolchainSaveReq saveReq = new ToolchainSaveReq();
        saveReq.setName(node.getName());
        saveReq.setType(node.getType());
        saveReq.setServerId(resolveServerId(node.getServerName(), serverNameToId));
        saveReq.setHomePath(node.getHomePath());
        saveReq.setRemark(node.getRemark());
        saveReq.setStatus(node.getStatus() == null ? 1 : node.getStatus());
        return saveReq;
    }

    private void importServices(List<ConfigBundle.ServiceNode> nodes, boolean overwrite, boolean dryRun,
                                ConfigImportResult result, Map<String, Long> serverNameToId) {
        for (ConfigBundle.ServiceNode node : safe(nodes)) {
            if (!StringUtils.hasText(node.getName())) {
                result.getWarnings().add("Skipped a service node without a name");
                continue;
            }
            DeployService existing = serviceRepository.findByName(node.getName());
            try {
                ServiceSaveReq saveReq = toServiceSaveReq(node, serverNameToId);
                validateServiceSaveReq(saveReq);
                if (existing == null) {
                    result.getServices().setCreated(result.getServices().getCreated() + 1);
                    if (!dryRun) {
                        deployServiceManager.save(saveReq);
                    }
                } else if (overwrite) {
                    result.getServices().setUpdated(result.getServices().getUpdated() + 1);
                    if (!dryRun) {
                        saveReq.setId(existing.getId());
                        deployServiceManager.save(saveReq);
                    }
                } else {
                    result.getServices().setSkipped(result.getServices().getSkipped() + 1);
                }
            } catch (Exception e) {
                recordFailure(result, result.getServices(), "service", node.getName(), e);
            }
        }
    }

    private ServiceSaveReq toServiceSaveReq(ConfigBundle.ServiceNode node, Map<String, Long> serverNameToId) {
        ServiceSaveReq saveReq = new ServiceSaveReq();
        saveReq.setName(node.getName());
        if (StringUtils.hasText(node.getDisplayName())) {
            saveReq.setDisplayName(node.getDisplayName());
        }
        if (StringUtils.hasText(node.getDeployType())) {
            saveReq.setDeployType(node.getDeployType());
        }
        if (StringUtils.hasText(node.getServiceType())) {
            saveReq.setServiceType(node.getServiceType());
        }
        saveReq.setDeployDir(node.getDeployDir());
        saveReq.setDefaultTag(node.getDefaultTag());
        saveReq.setTagEnvKey(node.getTagEnvKey());
        saveReq.setScriptCommands(node.getScriptCommands());
        saveReq.setPipelineSteps(node.getPipelineSteps());
        saveReq.setVariables(node.getVariables());
        saveReq.setDeployFiles(node.getDeployFiles());
        saveReq.setDefaultServerId(resolveServerId(node.getDefaultServerName(), serverNameToId));
        saveReq.setBuildServerId(resolveServerId(node.getBuildServerName(), serverNameToId));
        saveReq.setWebhookBranch(node.getWebhookBranch());
        if (node.getWebhookEnabled() != null) {
            saveReq.setWebhookEnabled(node.getWebhookEnabled());
        }
        saveReq.setCronExpression(node.getCronExpression());
        if (node.getCronEnabled() != null) {
            saveReq.setCronEnabled(node.getCronEnabled());
        }
        if (node.getNotifySuccess() != null) {
            saveReq.setNotifySuccess(node.getNotifySuccess());
        }
        if (node.getApprovalRequired() != null) {
            saveReq.setApprovalRequired(node.getApprovalRequired());
        }
        if (node.getCleanWorkspace() != null) {
            saveReq.setCleanWorkspace(node.getCleanWorkspace());
        }
        if (node.getAutoRollback() != null) {
            saveReq.setAutoRollback(node.getAutoRollback());
        }
        if (node.getSortOrder() != null) {
            saveReq.setSortOrder(node.getSortOrder());
        }
        saveReq.setRemark(node.getRemark());
        if (node.getStatus() != null) {
            saveReq.setStatus(node.getStatus());
        }
        // The three health-check fields are absent from the bundle: kept null since the manager skips nulls,
        // otherwise the request defaults would overwrite existing configs
        saveReq.setHealthCheckUrl(null);
        saveReq.setHealthTimeoutSeconds(null);
        saveReq.setHealthIntervalSeconds(null);
        return saveReq;
    }

    /**
     * dryRun never reaches the manager, so the request DTO's own validations are re-run on the import side
     * (same source as at persist time, so they cannot drift)
     */
    private void validateServiceSaveReq(ServiceSaveReq saveReq) {
        validateRequest(saveReq);
        saveReq.validateScriptCommands();
        saveReq.validateVariables();
        saveReq.validateDeployFiles();
        saveReq.validateCron();
        // Invalid cron expressions are normally only warned and skipped at scheduler registration; import
        // is a batch entry, so an invalid expression fails explicitly here instead of silently never firing
        if (saveReq.getCronEnabled() != null && saveReq.getCronEnabled() == 1
                && !CronExpression.isValidExpression(saveReq.getCronExpression().trim())) {
            throw new IllegalArgumentException("Invalid cron expression: " + saveReq.getCronExpression());
        }
    }

    private void importCredentials(List<ConfigBundle.CredentialNode> nodes, boolean overwrite, boolean dryRun,
                                   ConfigImportResult result) {
        for (ConfigBundle.CredentialNode node : safe(nodes)) {
            if (!StringUtils.hasText(node.getName())) {
                result.getWarnings().add("Skipped a credential node without a name");
                continue;
            }
            DeployCredential existing = credentialRepository.findByName(node.getName());
            try {
                CredentialSaveReq saveReq = toCredentialSaveReq(node);
                validateRequest(saveReq);
                saveReq.validate();
                if (existing == null) {
                    result.getCredentials().setCreated(result.getCredentials().getCreated() + 1);
                    if (!dryRun) {
                        DeployCredential credential = skeletonCredential(saveReq);
                        credentialRepository.insert(credential);
                    }
                } else if (overwrite) {
                    result.getCredentials().setUpdated(result.getCredentials().getUpdated() + 1);
                    if (!dryRun) {
                        saveReq.setId(existing.getId());
                        credentialManager.save(saveReq);
                    }
                } else {
                    result.getCredentials().setSkipped(result.getCredentials().getSkipped() + 1);
                }
            } catch (Exception e) {
                recordFailure(result, result.getCredentials(), "credential", node.getName(), e);
            }
        }
        if (!dryRun) {
            result.getWarnings().add("Credential secrets were not imported; re-enter them on the credential management page");
        }
    }

    /**
     * Same reason as servers: sanitized bundles carry no secret while the manager requires one on create,
     * so new entries land as skeletons for re-entry; overwriting an existing credential goes through
     * {@link CredentialManager#save(CredentialSaveReq)}, where an empty secret keeps the original ciphertext
     */
    private DeployCredential skeletonCredential(CredentialSaveReq req) {
        DeployCredential credential = new DeployCredential();
        credential.setName(req.getName());
        credential.setType(req.getType());
        credential.setUsername(StringUtils.hasText(req.getUsername()) ? req.getUsername().trim() : null);
        credential.setRemark(req.getRemark());
        credential.setStatus(req.getStatus());
        return credential;
    }

    private CredentialSaveReq toCredentialSaveReq(ConfigBundle.CredentialNode node) {
        CredentialSaveReq saveReq = new CredentialSaveReq();
        saveReq.setName(node.getName());
        saveReq.setType(node.getType());
        saveReq.setUsername(node.getUsername());
        saveReq.setRemark(node.getRemark());
        saveReq.setStatus(node.getStatus() == null ? 1 : node.getStatus());
        return saveReq;
    }

    // ==================== Helpers ====================

    /**
     * Resolves a server ID by name: prefers this import's mapping, falls back to the DB; a null name means
     * null ID (platform host)
     */
    private Long resolveServerId(String serverName, Map<String, Long> serverNameToId) {
        if (!StringUtils.hasText(serverName)) {
            return null;
        }
        Long id = serverNameToId.get(serverName);
        if (id != null) {
            return id;
        }
        DeployServer server = serverRepository.findByName(serverName);
        if (server != null) {
            serverNameToId.put(serverName, server.getId());
            return server.getId();
        }
        return null;
    }

    /**
     * Strips encrypted sensitive fields from step configs ({@code enc:} prefix), emptied for re-entry
     */
    private List<PipelineStepDef> stripStepSecrets(List<PipelineStepDef> steps) {
        if (steps == null) {
            return null;
        }
        for (PipelineStepDef step : steps) {
            Map<String, Object> config = step.getConfig();
            if (config == null) {
                continue;
            }
            for (Map.Entry<String, Object> entry : config.entrySet()) {
                if (entry.getValue() instanceof String str && str.startsWith(StepVariableResolver.ENC_PREFIX)) {
                    entry.setValue("");
                }
            }
        }
        return steps;
    }

    private <T> T readJson(String json, TypeReference<T> type) {
        if (!StringUtils.hasText(json)) {
            return null;
        }
        try {
            return objectMapper.readValue(json, type);
        } catch (Exception e) {
            log.warn("Failed to parse a config field's JSON, exporting as null", e);
            return null;
        }
    }

    private void validateRequest(Object target) {
        Set<ConstraintViolation<Object>> violations = validator.validate(target);
        if (violations.isEmpty()) {
            return;
        }
        throw new IllegalArgumentException(violations.stream()
                .sorted(Comparator.comparing((ConstraintViolation<Object> violation) ->
                        violation.getPropertyPath().toString()))
                .map(violation -> violation.getPropertyPath() + ": " + violation.getMessage())
                .collect(Collectors.joining("; ")));
    }

    /**
     * Bundles may come from other environments; one invalid entry must not invalidate the whole import:
     * only the current entry is rejected and the reason reported back
     */
    private void recordFailure(ConfigImportResult result, ConfigImportResult.EntityStat stat,
                               String kind, String name, Exception e) {
        stat.setFailed(stat.getFailed() + 1);
        String reason = StringUtils.hasText(e.getMessage()) ? e.getMessage() : e.getClass().getSimpleName();
        result.getErrors().add(kind + " [" + name + "] failed validation and was skipped: " + reason);
        log.warn("Config import entry rejected: {} [{}] - {}", kind, name, reason);
    }

    private <T> List<T> safe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
