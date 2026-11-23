package com.dockyard.server.module.toolchain.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.domain.entity.DeployService;
import com.fasterxml.jackson.core.type.TypeReference;
import com.dockyard.server.common.auth.UserContext;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.auth.Permissions;
import com.dockyard.server.common.ContainerDetector;
import com.dockyard.server.common.PageUtils;
import com.dockyard.server.common.Strings;
import com.dockyard.server.module.audit.service.AuditService;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.toolchain.repository.DeployToolchainRepository;
import com.dockyard.server.module.user.service.PermissionService;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.common.web.JenkinsBizException;
import com.dockyard.server.common.web.JenkinsErrorCode;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployToolchain;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import com.dockyard.server.domain.dto.req.ToolchainBatchAddReq;
import com.dockyard.server.domain.dto.req.ToolchainDetectReq;
import com.dockyard.server.domain.dto.req.ToolchainListReq;
import com.dockyard.server.domain.dto.req.ToolchainSaveReq;
import com.dockyard.server.domain.dto.req.ToolchainVerifyReq;
import com.dockyard.server.domain.dto.resp.ToolchainDetectResp;
import com.dockyard.server.domain.dto.resp.ToolchainReProbeResultResp;
import com.dockyard.server.domain.dto.resp.ToolchainResp;
import com.dockyard.server.domain.dto.resp.ToolchainUsageResp;
import com.dockyard.server.domain.dto.resp.ToolchainVerifyResp;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.util.StringUtils;

import java.io.File;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Build toolchain management (JDK/Maven/Node/Gradle environments registered per server)
 * <p>
 * A toolchain always belongs to one server (serverId is a real ID; the platform host is the is_local=1 record,
 * and local-execution decisions are uniformly made by {@link DeployServerManager#isLocal(Long)} — never by an
 * empty serverId); on save, a {@code {homePath}/bin/{binary}} version probe runs on the owning machine and
 * backfills the version, failures reject the save
 */
@Slf4j
@Service
public class ToolchainManager {

    /** Install-home charset: alphanumerics and common path symbols (Windows drive colon, backslash, space included) */
    private static final String HOME_PATH_CHARS = "^[A-Za-z0-9._/\\\\:()+\\- ]+$";

    /** Version-number extraction (auto-generates names during batch adoption, e.g. 17.0.20 / 3.9.6) */
    private static final Pattern VERSION_NUMBER = Pattern.compile("\\d+(?:\\.\\d+)+");

    private static final String FORMATTER_NULL_SAFE = "yyyy-MM-dd HH:mm:ss";

    /** last_probe_error column width (VARCHAR(500)): probe failure reasons truncated to column length */
    private static final int PROBE_ERROR_MAX = 500;

    @Autowired
    private DeployToolchainRepository toolchainRepository;

    @Autowired
    private DeployServiceRepository deployServiceRepository;

    @Autowired
    private DeployServerRepository deployServerRepository;

    @Autowired
    private DeployServerManager serverManager;

    @Autowired
    private SshExecutor sshExecutor;

    @Autowired
    private ToolchainDetector toolchainDetector;

    @Autowired
    private AuditService auditService;

    @Autowired
    private PermissionService permissionService;

    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper =
            new com.fasterxml.jackson.databind.ObjectMapper();

    /**
     * Paged query
     */
    public PageInfo<ToolchainResp> getList(ToolchainListReq req) {
        LambdaQueryWrapper<DeployToolchain> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(req.getName())) {
            wrapper.like(DeployToolchain::getName, req.getName());
        }
        if (StringUtils.hasText(req.getType())) {
            wrapper.eq(DeployToolchain::getType, req.getType());
        }
        if (req.getStatus() != null) {
            wrapper.eq(DeployToolchain::getStatus, req.getStatus());
        }
        if (req.getServerId() != null) {
            // serverId is always a real server ID (the platform host is the is_local=1 record ID); empty means no filter by machine
            wrapper.eq(DeployToolchain::getServerId, req.getServerId());
        }
        wrapper.orderByDesc(DeployToolchain::getCreatedAt);

        Page<DeployToolchain> resultPage = toolchainRepository.selectPage(
                new Page<>(req.getPageNum(), req.getPageSize()), wrapper);

        return PageUtils.of(resultPage, this::convertToResp);
    }

    /**
     * All enabled toolchains (pipeline step dropdown options)
     */
    public List<ToolchainResp> listEnabled() {
        return toolchainRepository.findEnabled().stream().map(this::convertToResp).toList();
    }

    /**
     * Create/update (probes {homePath}/bin/{binary} on the owning machine before save and backfills the version)
     */
    public ToolchainResp save(ToolchainSaveReq req) {
        DeployToolchain toolchain;
        if (req.getId() != null) {
            toolchain = requireToolchain(req.getId());
            DeployToolchain sameName = toolchainRepository.findByName(req.getName());
            if (sameName != null && !sameName.getId().equals(req.getId())) {
                throw new IllegalArgumentException("Toolchain name already exists: " + req.getName());
            }
        } else {
            if (toolchainRepository.findByName(req.getName()) != null) {
                throw new IllegalArgumentException("Toolchain name already exists: " + req.getName());
            }
            toolchain = new DeployToolchain();
        }

        String homePath = req.getHomePath().trim();
        validateHomePath(req.getType(), homePath);
        requireBuildServer(req.getServerId());
        requireUniquePath(req.getServerId(), req.getType(), homePath, req.getId());
        String version = probeVersion(req.getType(), homePath, req.getServerId());

        toolchain.setName(req.getName());
        toolchain.setType(req.getType());
        toolchain.setServerId(req.getServerId());
        toolchain.setHomePath(homePath);
        toolchain.setVersion(version);
        toolchain.setLastProbedAt(LocalDateTime.now());
        // Probing at save time is a hard check (failure throws and blocks), so reaching here means the probe passed
        toolchain.setLastProbeOk(true);
        toolchain.setLastProbeError(null);
        toolchain.setRemark(req.getRemark());
        toolchain.setStatus(req.getStatus());

        if (toolchain.getId() == null) {
            toolchainRepository.insert(toolchain);
        } else {
            toolchainRepository.updateById(toolchain);
        }
        auditService.record("toolchain_save", "toolchain", toolchain.getId(), toolchain.getName(),
                (req.getId() == null ? "Created" : "Updated") + " toolchain " + toolchain.getType() + " -> " + homePath);
        log.info("Saved build toolchain: {} ({}) -> {} @ {}", toolchain.getName(), toolchain.getType(), homePath,
                machineLabel(toolchain.getServerId()));
        return convertToResp(toolchain);
    }

    /**
     * Re-probes the version (manual refresh after a toolchain upgrade)
     */
    public ToolchainResp reProbe(Long id) {
        DeployToolchain toolchain = requireToolchain(id);
        // The pre-reprobe version is archived with the audit: which version was swapped to which is only known
        // at this moment after a toolchain upgrade
        String previousVersion = toolchain.getVersion();
        String version = probeVersion(toolchain.getType(), toolchain.getHomePath(), toolchain.getServerId());
        toolchain.setVersion(version);
        toolchain.setLastProbedAt(LocalDateTime.now());
        toolchain.setLastProbeOk(true);
        toolchain.setLastProbeError(null);
        toolchainRepository.updateById(toolchain);
        auditService.record("toolchain_reprobe", "toolchain", toolchain.getId(), toolchain.getName(),
                "Re-probed version -> " + version,
                AuditService.AuditExtra.builder()
                        .before("version=" + previousVersion)
                        .after("version=" + version)
                        .build());
        log.info("Re-probed toolchain version: {} -> {}", toolchain.getName(), version);
        return convertToResp(toolchain);
    }

    /**
     * Pre-save path verification: trial-probes the install dir on the owning machine; on failure returns the
     * reason instead of throwing (same probe logic as save's hard check, including JVM env injection and the
     * in-container hint, moving failures to before the save)
     */
    public ToolchainVerifyResp verify(ToolchainVerifyReq req) {
        String homePath = req.getHomePath() == null ? "" : req.getHomePath().trim();
        try {
            validateHomePath(req.getType(), homePath);
            requireBuildServer(req.getServerId());
            String version = probeVersion(req.getType(), homePath, req.getServerId());
            return ToolchainVerifyResp.builder().ok(true).version(version).build();
        } catch (Exception e) {
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            log.info("Toolchain path verification failed: {} -> {} @ {} - {}", req.getType(), homePath,
                    machineLabel(req.getServerId()), error);
            return ToolchainVerifyResp.builder().ok(false).error(Strings.truncate(error, PROBE_ERROR_MAX)).build();
        }
    }

    /**
     * Auto-detection: discovers JDK/Maven/Node/Gradle install dirs on the platform host or a given build machine
     */
    public List<ToolchainDetectResp> detect(ToolchainDetectReq req) {
        Long serverId = req.getServerId();
        requireBuildServer(serverId);
        if (serverManager.isLocal(serverId)) {
            // Platform-host detection carries the JDK toolchain env: version probing of Maven/Gradle candidate
            // dirs depends on JAVA_HOME
            return toolchainDetector.detect(req.getType(), serverId, localJdkEnv(serverId), null);
        }
        // Build-machine detection: SSH remote commands run a non-interactive shell (~/.bashrc not loaded),
        // so Maven/Gradle candidate probing is prefixed with the JAVA_HOME export of the JDK toolchain
        // registered on that machine
        return toolchainDetector.detect(req.getType(), serverId, Map.of(), remoteJdkExportPrefix(serverId));
    }

    /**
     * Batch adoption: writes checked detection results in one go, skips existing paths, names auto-generated as
     * type+version
     */
    public List<ToolchainResp> batchAdd(ToolchainBatchAddReq req) {
        requireBuildServer(req.getServerId());
        List<ToolchainResp> created = new ArrayList<>();
        for (ToolchainBatchAddReq.Item item : req.getItems()) {
            String homePath = item.getHomePath() == null ? "" : item.getHomePath().trim();
            validateHomePath(item.getType(), homePath);
            if (findSamePath(req.getServerId(), item.getType(), homePath) != null) {
                continue;
            }
            String version = probeVersion(item.getType(), homePath, req.getServerId());
            DeployToolchain toolchain = new DeployToolchain();
            toolchain.setName(uniqueName(item.getType(), version));
            toolchain.setType(item.getType());
            toolchain.setServerId(req.getServerId());
            toolchain.setHomePath(homePath);
            toolchain.setVersion(version);
            toolchain.setRemark("Auto-detected adoption");
            toolchain.setStatus(1);
            toolchainRepository.insert(toolchain);
            created.add(convertToResp(toolchain));
            auditService.record("toolchain_save", "toolchain", toolchain.getId(), toolchain.getName(),
                    "Auto-detected adoption " + item.getType() + " -> " + homePath + " @ " + machineLabel(req.getServerId()));
        }
        log.info("Batch-adopted toolchains: {} @ {}", created.size(), machineLabel(req.getServerId()));
        return created;
    }

    /**
     * Deletes (rejected by default when referenced by service pipelines; force=true deletes and auto-cleans
     * toolchainIds references in service steps)
     *
     * @return service names whose references were cleaned this time (empty list when nothing was cleaned, i.e.
     *         the deletion's impact scope)
     */
    public List<String> delete(Long id, boolean force) {
        DeployToolchain toolchain = requireToolchain(id);
        String usedBy = findReferencingServices(id);
        if (usedBy != null && !force) {
            throw new JenkinsBizException(JenkinsErrorCode.OPERATION_NOT_ALLOWED,
                    "Toolchain is referenced by services and cannot be deleted: " + usedBy
                            + "; you may force-delete and auto-clean the references in those services");
        }
        // Force-delete rewrites other services' pipeline steps — a cross-module write: @RequiresPermission has
        // "any-match" semantics and cannot express toolchain:delete AND service:edit both holding, so a second
        // business-layer check is required
        if (usedBy != null && !permissionService.resolve(UserContext.getUserId()).hasPermission(Permissions.SERVICE_EDIT)) {
            throw new JenkinsBizException(JenkinsErrorCode.PERMISSION_DENIED,
                    "Force deletion modifies these services' pipeline configs: " + usedBy + "; the Edit service permission is also required");
        }
        List<String> cleaned = force && usedBy != null ? clearReferences(id) : new ArrayList<>();
        toolchainRepository.deleteById(toolchain.getId());
        String detail = "Deleted toolchain" + (cleaned.isEmpty() ? ""
                : " (forced, cleaned step references in services: " + String.join(", ", cleaned) + ")");
        auditService.record("toolchain_delete", "toolchain", toolchain.getId(), toolchain.getName(), detail);
        log.info("Deleted build toolchain: {}{}", toolchain.getName(),
                cleaned.isEmpty() ? "" : " (forced, cleaned step references in " + cleaned.size() + " services)");
        return cleaned;
    }

    /**
     * Clears all references to the given toolchain from every service's pipeline steps (removes the ID from
     * step config.toolchainIds) — used on forced deletion
     */
    private List<String> clearReferences(Long toolchainId) {
        List<String> cleaned = new ArrayList<>();
        for (DeployService service : deployServiceRepository.selectList(null)) {
            String pipelineSteps = service.getPipelineSteps();
            if (pipelineSteps == null || !pipelineSteps.contains("toolchainIds")) {
                continue;
            }
            try {
                List<PipelineStepDef> steps = objectMapper.readValue(pipelineSteps,
                        new TypeReference<List<PipelineStepDef>>() { });
                boolean changed = false;
                for (PipelineStepDef step : steps) {
                    if (step.getConfig() == null
                            || !(step.getConfig().get("toolchainIds") instanceof List<?> ids)) {
                        continue;
                    }
                    List<Object> kept = new ArrayList<>();
                    for (Object raw : ids) {
                        if (!isTargetId(raw, toolchainId)) {
                            kept.add(raw);
                        }
                    }
                    if (kept.size() != ids.size()) {
                        changed = true;
                        if (kept.isEmpty()) {
                            step.getConfig().remove("toolchainIds");
                        } else {
                            step.getConfig().put("toolchainIds", kept);
                        }
                    }
                }
                if (changed) {
                    service.setPipelineSteps(objectMapper.writeValueAsString(steps));
                    deployServiceRepository.updateById(service);
                    cleaned.add(service.getName());
                }
            } catch (Exception ignore) {
                // Step-config parse failures must not block deletion
            }
        }
        return cleaned;
    }

    private boolean isTargetId(Object raw, Long toolchainId) {
        try {
            return toolchainId.equals(Long.valueOf(String.valueOf(raw)));
        } catch (NumberFormatException ignore) {
            return false;
        }
    }

    /**
     * Reference map of every toolchain (front-end list badges and delete-confirm display, preventing accidental removal)
     */
    public List<ToolchainUsageResp> usage() {
        Map<Long, List<ToolchainUsageResp.ServiceRef>> index = new LinkedHashMap<>();
        for (DeployService service : deployServiceRepository.selectList(null)) {
            String pipelineSteps = service.getPipelineSteps();
            if (pipelineSteps == null || !pipelineSteps.contains("toolchainIds")) {
                continue;
            }
            try {
                List<PipelineStepDef> steps = objectMapper.readValue(pipelineSteps,
                        new TypeReference<List<PipelineStepDef>>() { });
                for (PipelineStepDef step : steps) {
                    if (step.getConfig() == null
                            || !(step.getConfig().get("toolchainIds") instanceof List<?> ids)) {
                        continue;
                    }
                    for (Object raw : ids) {
                        Long toolchainId;
                        try {
                            toolchainId = Long.valueOf(String.valueOf(raw));
                        } catch (NumberFormatException ignore) {
                            continue;
                        }
                        List<ToolchainUsageResp.ServiceRef> refs =
                                index.computeIfAbsent(toolchainId, key -> new ArrayList<>());
                        boolean exists = refs.stream().anyMatch(ref -> ref.getServiceId().equals(service.getId()));
                        if (!exists) {
                            refs.add(ToolchainUsageResp.ServiceRef.builder()
                                    .serviceId(service.getId())
                                    .serviceName(service.getName())
                                    .build());
                        }
                    }
                }
            } catch (Exception ignore) {
                // Step-config parse failures do not affect the usage stats
            }
        }
        return index.entrySet().stream()
                .map(entry -> ToolchainUsageResp.builder()
                        .toolchainId(entry.getKey())
                        .services(entry.getValue())
                        .build())
                .toList();
    }

    /** Re-probe batch concurrency (SSH/process probes dominate; keep it low to avoid overloading build machines) */
    private static final int RE_PROBE_PARALLELISM = 4;

    /** Re-probe batch executor (daemon threads, used only by reProbeAll) */
    private final ExecutorService reProbeExecutor = Executors.newFixedThreadPool(RE_PROBE_PARALLELISM, r -> {
        Thread thread = new Thread(r, "toolchain-reprobe");
        thread.setDaemon(true);
        return thread;
    });

    @PreDestroy
    public void shutdownReProbeExecutor() {
        reProbeExecutor.shutdownNow();
    }

    /**
     * Batch re-probes every enabled toolchain (4-way concurrency) and backfills the last probed time.
     * <p>
     * The version is a static snapshot taken at save time and goes stale after tool upgrades/migrations;
     * failed entries keep their old version and carry an error (meaning the toolchain is unavailable on its
     * owning machine and builds using it will fail)
     */
    public List<ToolchainReProbeResultResp> reProbeAll() {
        List<DeployToolchain> toolchains = toolchainRepository.findEnabled();
        List<Future<ToolchainReProbeResultResp>> futures = new ArrayList<>();
        for (DeployToolchain toolchain : toolchains) {
            futures.add(reProbeExecutor.submit(() -> reProbeOne(toolchain)));
        }
        List<ToolchainReProbeResultResp> results = new ArrayList<>();
        for (int i = 0; i < futures.size(); i++) {
            DeployToolchain toolchain = toolchains.get(i);
            try {
                results.add(futures.get(i).get());
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                results.add(reProbeFailed(toolchain, "Re-probe interrupted"));
                // The thread already carries the interrupt flag; another get() would rethrow immediately,
                // so finalize the remaining entries as not executed
                for (int j = i + 1; j < futures.size(); j++) {
                    results.add(reProbeFailed(toolchains.get(j), "Not executed (batch interrupted)"));
                }
                break;
            } catch (Exception e) {
                // reProbeOne swallows business exceptions, so reaching here means the future itself blew up.
                // The failure must be kept per entry: silently dropping one would make the front end
                // think that toolchain is not enabled
                results.add(reProbeFailed(toolchain,
                        e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage()));
            }
        }
        long okCount = results.stream().filter(item -> Boolean.TRUE.equals(item.getOk())).count();
        auditService.record("toolchain_reprobe_all", "toolchain", null, null,
                "Batch toolchain re-probe: " + okCount + " succeeded / " + results.size() + " total");
        log.info("Batch toolchain re-probe finished: {}/{} succeeded", okCount, results.size());
        return results;
    }

    /** Failure-entry fallback: mirrors reProbeOne's failure branch so the front end can pinpoint the failed toolchain */
    private ToolchainReProbeResultResp reProbeFailed(DeployToolchain toolchain, String error) {
        return ToolchainReProbeResultResp.builder()
                .id(toolchain.getId())
                .name(toolchain.getName())
                .ok(false)
                .error(Strings.truncate(error, PROBE_ERROR_MAX))
                .build();
    }

    /**
     * Single re-probe: on success updates version and time; on failure keeps the old version,
     * updates only the time, and records the reason
     */
    private ToolchainReProbeResultResp reProbeOne(DeployToolchain toolchain) {
        try {
            String version = probeVersion(toolchain.getType(), toolchain.getHomePath(), toolchain.getServerId());
            toolchain.setVersion(version);
            toolchain.setLastProbedAt(LocalDateTime.now());
            toolchain.setLastProbeOk(true);
            toolchain.setLastProbeError(null);
            toolchainRepository.updateById(toolchain);
            return ToolchainReProbeResultResp.builder()
                    .id(toolchain.getId())
                    .name(toolchain.getName())
                    .ok(true)
                    .version(version)
                    .build();
        } catch (Exception e) {
            String error = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            // Persist the failure state: keep the old version snapshot, update only the time and failure
            // reason so the list still flags it red after refresh
            toolchain.setLastProbedAt(LocalDateTime.now());
            toolchain.setLastProbeOk(false);
            toolchain.setLastProbeError(Strings.truncate(error, PROBE_ERROR_MAX));
            toolchainRepository.updateById(toolchain);
            log.warn("Toolchain re-probe failed: {} @ {} - {}", toolchain.getName(), toolchain.getHomePath(), error);
            return ToolchainReProbeResultResp.builder()
                    .id(toolchain.getId())
                    .name(toolchain.getName())
                    .ok(false)
                    .error(error)
                    .build();
        }
    }

    /**
     * Scans every service pipeline and returns the names of services referencing the given toolchain
     * (comma-joined); null when unreferenced
     */
    private String findReferencingServices(Long toolchainId) {
        List<DeployService> services = deployServiceRepository.selectList(null);
        List<String> names = new java.util.ArrayList<>();
        for (DeployService service : services) {
            String pipelineSteps = service.getPipelineSteps();
            if (pipelineSteps == null || !pipelineSteps.contains("toolchainIds")) {
                continue;
            }
            try {
                List<PipelineStepDef> steps = objectMapper.readValue(pipelineSteps,
                        new TypeReference<List<PipelineStepDef>>() { });
                boolean used = false;
                for (PipelineStepDef step : steps) {
                    if (step.getConfig() != null
                            && step.getConfig().get("toolchainIds") instanceof List<?> ids
                            && idsContains(ids, toolchainId)) {
                        used = true;
                        break;
                    }
                }
                if (used) {
                    names.add(service.getName());
                }
            } catch (Exception ignore) {
                // Step-config parse failures do not affect the deletion check
            }
        }
        return names.isEmpty() ? null : String.join(", ", names);
    }

    private boolean idsContains(List<?> ids, Long toolchainId) {
        for (Object raw : ids) {
            try {
                if (toolchainId.equals(Long.valueOf(String.valueOf(raw)))) {
                    return true;
                }
            } catch (NumberFormatException ignore) {
                // Ignore non-numeric elements
            }
        }
        return false;
    }

    /**
     * Platform-host build environment variables (used when a source-build step runs in host mode on the platform host)
     * <ul>
     *   <li>Injects only toolchains owned by the platform host (build-machine paths are meaningless locally)</li>
     *   <li>All types: PATH gets {homePath}/bin prepended</li>
     *   <li>jdk: also injects JAVA_HOME; gradle: also injects GRADLE_HOME</li>
     * </ul>
     */
    public Map<String, String> buildEnv(List<Long> ids) {
        Map<String, String> env = new HashMap<>();
        String pathPrefix = "";
        for (Long id : ids) {
            DeployToolchain toolchain = requireToolchain(id);
            if (toolchain.getStatus() == null || toolchain.getStatus() != 1) {
                throw new IllegalStateException("Toolchain is disabled: " + toolchain.getName());
            }
            requireProbeHealthy(toolchain);
            if (!serverManager.isLocal(toolchain.getServerId())) {
                log.warn("Toolchain {} belongs to build machine {}; ignored when building on the platform host",
                        toolchain.getName(), machineLabel(toolchain.getServerId()));
                continue;
            }
            // Windows env-var paths use backslashes: forward-slash PATH entries may go unrecognized by child processes
            String home = LocalShell.normalizeHomePath(toolchain.getHomePath());
            pathPrefix = home + File.separator + "bin" + File.pathSeparator + pathPrefix;
            switch (toolchain.getType()) {
                case "jdk" -> env.put("JAVA_HOME", home);
                case "gradle" -> env.put("GRADLE_HOME", home);
                default -> { }
            }
        }
        if (!pathPrefix.isEmpty()) {
            env.put("PATH", pathPrefix + System.getenv().getOrDefault("PATH", ""));
        }
        return env;
    }

    /**
     * Toolchain env-var prefix for a build machine (SSH remote): toolchains owned by that machine are
     * concatenated into an env-var prefix prepended to the build command
     * <ul>
     *   <li>Linux/macOS paths (starting with /): POSIX syntax {@code export JAVA_HOME='...'; export PATH='...'/bin:"$PATH"; }</li>
     *   <li>Windows drive paths (e.g. D:\tools\jdk-21): cmd syntax {@code set "JAVA_HOME=D:\..."&& set "PATH=...;%PATH%"&& }
     *       (Windows OpenSSH defaults to cmd as the shell; java.exe/mvn.cmd resolve via PATHEXT)</li>
     * </ul>
     *
     * @return the prefix string, empty when no usable toolchain
     */
    public String remoteEnvPrefix(List<Long> ids, Long buildServerId) {
        if (buildServerId == null) {
            return "";
        }
        StringBuilder prefix = new StringBuilder();
        for (Long id : ids) {
            DeployToolchain toolchain = requireToolchain(id);
            if (toolchain.getStatus() == null || toolchain.getStatus() != 1) {
                throw new IllegalStateException("Toolchain is disabled: " + toolchain.getName());
            }
            requireProbeHealthy(toolchain);
            if (!buildServerId.equals(toolchain.getServerId())) {
                continue;
            }
            appendEnvPrefix(prefix, toolchain.getType(), toolchain.getHomePath().trim());
        }
        return prefix.toString();
    }

    /**
     * Appends an env-var prefix shaped by path style: POSIX uses export, Windows drive paths use cmd's set
     * (the prefix must be prepended to every command: SSH runs commands one by one, each in a fresh shell
     * where set/export do not survive)
     */
    static void appendEnvPrefix(StringBuilder prefix, String type, String home) {
        while (home.length() > 1 && (home.endsWith("/") || home.endsWith("\\"))) {
            home = home.substring(0, home.length() - 1);
        }
        if (LocalShell.isWindowsStylePath(home)) {
            String winHome = home.replace('/', '\\');
            switch (type) {
                case "jdk" -> prefix.append("set \"JAVA_HOME=").append(winHome).append("\"&& ");
                case "gradle" -> prefix.append("set \"GRADLE_HOME=").append(winHome).append("\"&& ");
                default -> { }
            }
            prefix.append("set \"PATH=").append(winHome).append("\\bin;%PATH%\"&& ");
            return;
        }
        String quoted = "'" + home + "'";
        switch (type) {
            case "jdk" -> prefix.append("export JAVA_HOME=").append(quoted).append("; ");
            case "gradle" -> prefix.append("export GRADLE_HOME=").append(quoted).append("; ");
            default -> { }
        }
        prefix.append("export PATH=").append(quoted).append("/bin:\"$PATH\"; ");
    }

    private DeployToolchain requireToolchain(Long id) {
        DeployToolchain toolchain = toolchainRepository.selectById(id);
        if (toolchain == null) {
            throw new IllegalArgumentException("Toolchain not found");
        }
        return toolchain;
    }

    /**
     * Pre-build validation: blocks toolchains whose last probe failed, moving the failure from a cryptic
     * build-step command error (e.g. java: not found) to an actionable message; status stays enabled —
     * transient glitches (SSH flapping) never disable anything, and a successful re-probe lifts the block
     */
    private void requireProbeHealthy(DeployToolchain toolchain) {
        if (!Boolean.FALSE.equals(toolchain.getLastProbeOk())) {
            return;
        }
        String reason = toolchain.getLastProbeError() == null ? "reason unknown" : toolchain.getLastProbeError();
        throw new IllegalStateException("Toolchain \"" + toolchain.getName() + "\" failed its last probe: " + reason
                + "; go to Build Environments, re-probe or fix the install path, then retry");
    }

    /**
     * Validates the install home: absolute path with a safe charset
     * <p>
     * A toolchain may live on a build machine (Linux path /opt/jdk-21) or the platform host (Windows path
     * D:\tools\jdk-21), so both notations are accepted; actual usability is settled by the probe on the
     * owning machine
     */
    private void validateHomePath(String type, String homePath) {
        if (!ToolchainProbe.isSupportedType(type)) {
            throw new IllegalArgumentException("Unsupported toolchain type: " + type);
        }
        String value = homePath == null ? "" : homePath.trim();
        boolean posixAbsolute = value.length() > 1 && value.startsWith("/");
        if ((!posixAbsolute && !LocalShell.isAbsoluteLocalPath(value))
                || !value.matches(HOME_PATH_CHARS)
                || value.contains("..")) {
            throw new IllegalArgumentException("Invalid install home (must be an absolute path; Linux like /opt/jdk-21, "
                    + "Windows like D:\\tools\\jdk-21): " + homePath);
        }
    }

    /**
     * Probes the version on the toolchain's owning machine: the platform host runs the process directly,
     * build machines go over SSH
     * <p>
     * Maven/Gradle launch scripts rely on JAVA_HOME to find java: local probes automatically inject the
     * enabled JDK toolchain registered on the platform host (ProcessBuilder bypasses the shell, so
     * ~/.bashrc and other interactive configs never load), aligned with the injection used at build time
     * by {@link #buildEnv(List)}
     */
    private String probeVersion(String type, String homePath, Long serverId) {
        if (serverManager.isLocal(serverId)) {
            try {
                if (needsJvm(type)) {
                    Map<String, String> env = localJdkEnv(serverId);
                    try {
                        return ToolchainProbe.probeLocal(type, homePath, env);
                    } catch (IllegalArgumentException e) {
                        if (env.isEmpty()) {
                            throw new IllegalArgumentException(e.getMessage()
                                    + "; hint: Maven/Gradle probing needs a JDK — register an enabled JDK toolchain"
                                    + " on the platform host first (its JAVA_HOME is injected automatically when saving"
                                    + " Maven/Gradle), or set JAVA_HOME correctly in the platform process environment");
                        }
                        throw e;
                    }
                }
                return ToolchainProbe.probeLocal(type, homePath);
            } catch (IllegalArgumentException e) {
                // In container deployments the platform host = the container itself: unmounted host paths are
                // a common probe-failure root cause, so append an actionable hint
                if (ContainerDetector.isInContainer()) {
                    throw new IllegalArgumentException(e.getMessage() + ContainerDetector.localContainerHint());
                }
                throw e;
            }
        }
        DeployServerManager.ServerWithCredential holder = serverManager.loadWithCredential(serverId);
        if (needsJvm(type)) {
            String envPrefix = remoteJdkExportPrefix(serverId);
            try {
                return ToolchainProbe.probeRemote(sshExecutor, holder.server(), holder.plainCredential(),
                        type, homePath, envPrefix);
            } catch (IllegalArgumentException e) {
                // Both branches get an actionable hint: no JDK registered / registered but the injected JDK env is broken
                String hint = envPrefix == null
                        ? "; hint: Maven/Gradle probing needs a JDK — register an enabled JDK toolchain"
                          + " on this build machine first (its JAVA_HOME is injected automatically when probing"
                          + " Maven/Gradle over SSH)"
                        : "; hint: the registered JDK toolchain env was injected yet a JAVA_HOME error still occurred"
                          + " — check that JDK toolchain's path, status, and availability (a re-probe can verify)";
                throw new IllegalArgumentException(e.getMessage() + hint);
            }
        }
        return ToolchainProbe.probeRemote(sshExecutor, holder.server(), holder.plainCredential(), type, homePath);
    }

    /** Maven/Gradle launch scripts rely on JAVA_HOME to find java, so probing must inject the JDK env */
    private static boolean needsJvm(String type) {
        return "maven".equals(type) || "gradle".equals(type);
    }

    /**
     * Platform-host JDK toolchain env vars (for Maven/Gradle version probing): takes the first enabled jdk
     * toolchain on the is_local=1 record and injects JAVA_HOME plus a PATH prefix; returns an empty Map when
     * unregistered, letting the probe fall back to the platform process env
     */
    private Map<String, String> localJdkEnv(Long localServerId) {
        DeployToolchain jdk = null;
        for (DeployToolchain toolchain : toolchainRepository.findByServer(localServerId)) {
            if ("jdk".equals(toolchain.getType())
                    && toolchain.getStatus() != null && toolchain.getStatus() == 1) {
                jdk = toolchain;
                break;
            }
        }
        if (jdk == null) {
            return Map.of();
        }
        // Same as buildEnv: normalizeHomePath unifies to forward slashes; on Windows child processes tolerate mixed separators
        String home = LocalShell.normalizeHomePath(jdk.getHomePath());
        Map<String, String> env = new HashMap<>();
        env.put("JAVA_HOME", home);
        env.put("PATH", home + File.separator + "bin" + File.pathSeparator
                + System.getenv().getOrDefault("PATH", ""));
        return env;
    }

    /**
     * SSH env-var prefix of the build machine's JDK toolchain (for remote Maven/Gradle probing): takes the
     * first enabled jdk toolchain on that machine and builds it via appendEnvPrefix as
     * {@code export JAVA_HOME='...'; export PATH='...'/bin:"$PATH"; } (automatically set syntax on Windows machines);
     * returns null when unregistered, letting the probe fall back to the remote default env
     */
    private String remoteJdkExportPrefix(Long serverId) {
        DeployToolchain jdk = null;
        for (DeployToolchain toolchain : toolchainRepository.findByServer(serverId)) {
            if ("jdk".equals(toolchain.getType())
                    && toolchain.getStatus() != null && toolchain.getStatus() == 1) {
                jdk = toolchain;
                break;
            }
        }
        if (jdk == null) {
            return null;
        }
        StringBuilder prefix = new StringBuilder();
        appendEnvPrefix(prefix, "jdk", LocalShell.normalizeHomePath(jdk.getHomePath()));
        return prefix.toString();
    }

    /**
     * Validates the toolchain's owning machine: must be an existing server; the platform host (is_local=1
     * record) passes straight through, anything else must be build-purposed (build-only/both) and enabled
     */
    private void requireBuildServer(Long serverId) {
        if (serverId == null) {
            throw new IllegalArgumentException("A toolchain must belong to a server; select its owning machine");
        }
        DeployServer server = deployServerRepository.selectById(serverId);
        if (server == null) {
            throw new IllegalArgumentException("Build machine not found: #" + serverId);
        }
        // The platform-host record never goes through SSH (runs locally) and is exempt from the build-purpose check
        if (!serverManager.isLocal(serverId) && !serverManager.isBuildable(serverId)) {
            throw new IllegalArgumentException("Server purpose is not build-only/both or it is disabled; it cannot host toolchains: "
                    + server.getName());
        }
    }

    /**
     * The same type+path on one machine can be managed only once (self excluded when editing)
     */
    private void requireUniquePath(Long serverId, String type, String homePath, Long selfId) {
        DeployToolchain same = findSamePath(serverId, type, homePath);
        if (same != null && (selfId == null || !same.getId().equals(selfId))) {
            throw new IllegalArgumentException("A toolchain with the same path already exists on this machine: "
                    + same.getName() + " (" + same.getHomePath() + ")");
        }
    }

    private DeployToolchain findSamePath(Long serverId, String type, String homePath) {
        String key = normalizePath(homePath);
        for (DeployToolchain toolchain : toolchainRepository.findByServer(serverId)) {
            if (toolchain.getType() != null && toolchain.getType().equals(type)
                    && normalizePath(toolchain.getHomePath()).equals(key)) {
                return toolchain;
            }
        }
        return null;
    }

    /**
     * Auto-generates the toolchain name: type + version (e.g. jdk-17.0.20), appending a suffix on name collisions
     */
    private String uniqueName(String type, String version) {
        String base = type;
        if (StringUtils.hasText(version)) {
            Matcher matcher = VERSION_NUMBER.matcher(version);
            if (matcher.find()) {
                base = type + "-" + matcher.group();
            }
        }
        String name = base;
        int index = 2;
        while (toolchainRepository.findByName(name) != null) {
            name = base + "-" + index;
            index++;
        }
        return name;
    }

    private String machineLabel(Long serverId) {
        if (serverId == null) {
            return "unknown machine";
        }
        DeployServer server = deployServerRepository.selectById(serverId);
        return server == null ? "#" + serverId : server.getName();
    }

    /** Path normalization: unified separators, trailing slash trimmed, lowercased — compares whether two entries are the same install */
    private String normalizePath(String homePath) {
        if (homePath == null) {
            return "";
        }
        String value = homePath.trim().replace('\\', '/');
        while (value.length() > 1 && value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.toLowerCase(java.util.Locale.ROOT);
    }

    private ToolchainResp convertToResp(DeployToolchain toolchain) {
        DeployServer server = toolchain.getServerId() == null
                ? null
                : deployServerRepository.selectById(toolchain.getServerId());
        return ToolchainResp.builder()
                .id(toolchain.getId())
                .name(toolchain.getName())
                .type(toolchain.getType())
                .serverId(toolchain.getServerId())
                .serverName(server == null ? null : server.getName())
                .homePath(toolchain.getHomePath())
                .version(toolchain.getVersion())
                .lastProbedAt(toolchain.getLastProbedAt() == null ? null
                        : toolchain.getLastProbedAt().format(java.time.format.DateTimeFormatter.ofPattern(FORMATTER_NULL_SAFE)))
                .lastProbeOk(toolchain.getLastProbeOk())
                .lastProbeError(toolchain.getLastProbeError())
                .remark(toolchain.getRemark())
                .status(toolchain.getStatus())
                .createdAt(toolchain.getCreatedAt() == null ? null
                        : toolchain.getCreatedAt().format(java.time.format.DateTimeFormatter.ofPattern(FORMATTER_NULL_SAFE)))
                .updatedAt(toolchain.getUpdatedAt() == null ? null
                        : toolchain.getUpdatedAt().format(java.time.format.DateTimeFormatter.ofPattern(FORMATTER_NULL_SAFE)))
                .build();
    }
}
