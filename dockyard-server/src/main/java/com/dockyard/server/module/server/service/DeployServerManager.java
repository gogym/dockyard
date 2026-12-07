package com.dockyard.server.module.server.service;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.dockyard.server.common.page.PageInfo;
import com.dockyard.server.common.ContainerDetector;
import com.dockyard.server.common.PageUtils;
import com.dockyard.server.module.env.repository.DeployEnvRepository;
import com.dockyard.server.module.server.repository.DeployServerRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.toolchain.repository.DeployToolchainRepository;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployEnv;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.dto.req.LocalRediscoverReq;
import com.dockyard.server.domain.dto.req.LocalServerReq;
import com.dockyard.server.domain.dto.req.ServerListReq;
import com.dockyard.server.domain.dto.req.ServerSaveReq;
import com.dockyard.server.domain.dto.req.ServerTestReq;
import com.dockyard.server.domain.dto.resp.LocalDetectResp;
import com.dockyard.server.domain.dto.resp.ServerDeleteCheckResp;
import com.dockyard.server.domain.dto.resp.ServerResp;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.net.Inet4Address;
import java.net.InetAddress;
import java.net.NetworkInterface;
import java.net.UnknownHostException;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Target server management
 */
@Slf4j
@Service
public class DeployServerManager {

    private static final DateTimeFormatter FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    @Autowired
    private DeployServerRepository deployServerRepository;

    @Autowired
    private DeployEnvRepository deployEnvRepository;

    @Autowired
    private CredentialCipher credentialCipher;

    @Autowired
    private SshExecutor sshExecutor;

    @Autowired
    private DeployServiceRepository deployServiceRepository;

    @Autowired
    private DeployToolchainRepository deployToolchainRepository;

    /**
     * Paged query
     */
    public PageInfo<ServerResp> getList(ServerListReq req) {
        LambdaQueryWrapper<DeployServer> wrapper = new LambdaQueryWrapper<>();
        if (StringUtils.hasText(req.getName())) {
            wrapper.like(DeployServer::getName, req.getName());
        }
        if (StringUtils.hasText(req.getHost())) {
            wrapper.like(DeployServer::getHost, req.getHost());
        }
        if (req.getStatus() != null) {
            wrapper.eq(DeployServer::getStatus, req.getStatus());
        }
        // The built-in platform-host record sorts first, the rest by created time descending
        wrapper.orderByDesc(DeployServer::getIsLocal)
                .orderByDesc(DeployServer::getCreatedAt);

        Page<DeployServer> page = new Page<>(req.getPageNum(), req.getPageSize());
        Page<DeployServer> resultPage = deployServerRepository.selectPage(page, wrapper);

        return PageUtils.of(resultPage, this::convertToResp);
    }

    /**
     * Create/update (an empty credential on edit means "unchanged")
     */
    public ServerResp save(ServerSaveReq req) {
        DeployServer server;
        if (req.getId() != null) {
            server = deployServerRepository.selectById(req.getId());
            if (server == null) {
                throw new IllegalArgumentException("Server not found");
            }
            // Built-in platform-host record: SSH connection info/credential keep their built-in values;
            // only non-sensitive fields (name/role/env assignment/remark/status) are editable
            if (isLocal(server)) {
                if (!StringUtils.hasText(req.getName())) {
                    throw new IllegalArgumentException("Server name is required");
                }
                String name = req.getName().trim();
                DeployServer sameName = deployServerRepository.findByName(name);
                if (sameName != null && !sameName.getId().equals(server.getId())) {
                    throw new IllegalArgumentException("Server name already exists: " + name);
                }
                server.setName(name);
                server.setRole(normalizeRole(req.getRole()));
                server.setEnvId(validatedEnvId(req.getEnvId()));
                server.setGitProxy(normalizeProxy(req.getGitProxy()));
                server.setRemark(req.getRemark());
                server.setStatus(req.getStatus());
                deployServerRepository.updateById(server);
                log.info("Updated the built-in platform-host record (name/role/proxy/remark/status)");
                // The proxy is resolved lazily per in-process connection (repo browsing, notifications)
                // by PlatformProxyResolver, so there is no JVM-global state to refresh here
                return convertToResp(server);
            }
            // Name uniqueness (excluding itself)
            DeployServer sameName = deployServerRepository.findByName(req.getName());
            if (sameName != null && !sameName.getId().equals(req.getId())) {
                throw new IllegalArgumentException("Server name already exists: " + req.getName());
            }
        } else {
            if (!StringUtils.hasText(req.getCredential())) {
                throw new IllegalArgumentException("A credential is required when adding a server");
            }
            if (CredentialCipher.isMasked(req.getCredential())) {
                throw new IllegalArgumentException("The credential for a new server cannot be the masked echo value; enter the real password or private key");
            }
            if (deployServerRepository.findByName(req.getName()) != null) {
                throw new IllegalArgumentException("Server name already exists: " + req.getName());
            }
            server = new DeployServer();
        }

        server.setName(req.getName());
        server.setHost(req.getHost());
        server.setSshPort(req.getSshPort());
        server.setSshUser(req.getSshUser());
        server.setAuthType(req.getAuthType());
        server.setRole(normalizeRole(req.getRole()));
        server.setEnvId(validatedEnvId(req.getEnvId()));
        server.setGitProxy(normalizeProxy(req.getGitProxy()));
        server.setRemark(req.getRemark());
        server.setStatus(req.getStatus());
        // The mask is the query API's echo value, not the credential: submitting it back as-is on edit
        // must mean "unchanged", otherwise the real credential gets overwritten by the encrypted ******
        // and the next deploy cannot connect, with no clue pointing here
        if (StringUtils.hasText(req.getCredential()) && !CredentialCipher.isMasked(req.getCredential())) {
            server.setCredential(credentialCipher.encrypt(req.getCredential()));
        }

        if (server.getId() == null) {
            deployServerRepository.insert(server);
        } else {
            deployServerRepository.updateById(server);
        }
        log.info("Saved server config: {} ({}@{})", server.getName(), server.getSshUser(), server.getHost());
        return convertToResp(server);
    }

    /**
     * Delete (the platform-host record is handled like any standard server): toolchains owned by this
     * server are cascade-deleted, avoiding dangling records pointing at the removed machine;
     * build machines/deploy targets referencing it fail explicitly on next use, and it can be re-added
     * via the add drawer's "platform host" re-discovery
     */
    @Transactional(rollbackFor = Exception.class)
    public void delete(Long id) {
        DeployServer server = requireServer(id);
        deployServerRepository.deleteById(server.getId());
        int removedToolchains = deployToolchainRepository.deleteByServer(server.getId());
        log.info("Deleted server config: {} (cascade-deleted {} owned toolchains)", server.getName(), removedToolchains);
    }

    /**
     * Pre-delete reference check: counts services referencing this server (as build machine/default
     * deploy target) and owned toolchains, for the front end's confirmation dialog (service references
     * do not block deletion; toolchains are deleted along with the server)
     */
    public ServerDeleteCheckResp deleteCheck(Long id) {
        DeployServer server = requireServer(id);
        List<DeployService> referenced = deployServiceRepository.findByServerReference(server.getId());
        long toolchainCount = deployToolchainRepository.countByServer(server.getId());
        return ServerDeleteCheckResp.builder()
                .serviceCount(referenced.size())
                .serviceNames(referenced.stream().map(DeployService::getName).toList())
                .toolchainCount((int) toolchainCount)
                .build();
    }

    /**
     * SSH connectivity test
     */
    public boolean testSsh(Long id) {
        DeployServer server = requireServer(id);
        if (isLocal(server)) {
            throw new IllegalArgumentException("The platform host is not accessed over SSH; no connectivity test needed");
        }
        String plainCredential = credentialCipher.decrypt(server.getCredential());
        if (plainCredential == null) {
            throw new IllegalStateException("Credential decryption failed; re-enter the credential");
        }
        return sshExecutor.testConnection(server, plainCredential);
    }

    /**
     * SSH connectivity test (tests directly from parameters, nothing persisted; used by the add/edit drawer)
     * <p>
     * Host/port/user/authType always come from the request: the drawer must test what the user is looking at.
     * Only the credential may fall back to the saved record, because the edit drawer deliberately does not
     * re-display it
     */
    public boolean testSshByParams(ServerTestReq req) {
        DeployServer server = new DeployServer();
        server.setHost(req.getHost());
        server.setSshPort(req.getSshPort());
        server.setSshUser(req.getSshUser());
        server.setAuthType(req.getAuthType());
        return sshExecutor.testConnection(server, resolveTestCredential(req));
    }

    /**
     * Credential for {@link #testSshByParams}: the request value when present, otherwise the stored one of
     * {@link ServerTestReq#getId()} (blank and the masked echo both mean "unchanged", same convention as
     * {@link #save}). Rejects what cannot be tested honestly instead of falling back to the whole saved record:
     * that shortcut made a test pass against the old host/port/user and, worse, fail for reasons unrelated to
     * the values being tested
     */
    private String resolveTestCredential(ServerTestReq req) {
        String credential = req.getCredential();
        boolean reuseStored = !StringUtils.hasText(credential) || CredentialCipher.isMasked(credential);
        if (!reuseStored) {
            return credential;
        }
        if (req.getId() == null) {
            throw new IllegalArgumentException("Credential must not be empty");
        }
        DeployServer stored = requireServer(req.getId());
        if (isLocal(stored)) {
            throw new IllegalArgumentException("The platform host is not accessed over SSH; no connectivity test needed");
        }
        // The stored credential belongs to one auth type. Testing a switched type with the old secret reports
        // "connection failed" for a key that was never offered, sending the user to debug the wrong thing
        String storedAuthType = StringUtils.hasText(stored.getAuthType()) ? stored.getAuthType() : "password";
        if (!storedAuthType.equals(req.getAuthType())) {
            throw new IllegalArgumentException("Auth type changed from " + storedAuthType + " to " + req.getAuthType()
                    + "; the stored credential does not apply, re-enter it to test the new auth type");
        }
        String plainCredential = credentialCipher.decrypt(stored.getCredential());
        if (plainCredential == null) {
            throw new IllegalStateException("Credential decryption failed; re-enter the credential");
        }
        return plainCredential;
    }

    /**
     * Fetches a server by ID (including the decrypted credential plaintext, for internal deploy chains only)
     */
    public ServerWithCredential loadWithCredential(Long id) {
        DeployServer server = requireServer(id);
        if (isLocal(server)) {
            // The platform host is not accessed over SSH; deploy/monitor chains must not point at the
            // built-in record (build machines are resolved to local execution by DeployTaskEngine)
            throw new IllegalStateException("The platform host is not accessed over SSH: " + server.getName());
        }
        String plainCredential = credentialCipher.decrypt(server.getCredential());
        if (plainCredential == null) {
            throw new IllegalStateException("Credential decryption failed; re-enter the server credential: " + server.getName());
        }
        return new ServerWithCredential(server, plainCredential);
    }

    /**
     * Fetches a server by ID (no credential), for platform-host non-SSH chains (local deploy target,
     * local patrol/resource collection). For remote servers use {@link #loadWithCredential(Long)}.
     */
    public DeployServer loadServer(Long id) {
        return requireServer(id);
    }

    /**
     * Whether a server can build (same criteria for platform host and remote servers: enabled and
     * role builder/both)
     */
    public boolean isBuildable(Long id) {
        DeployServer server = id == null ? null : deployServerRepository.selectById(id);
        if (server == null || server.getStatus() == null || server.getStatus() != 1) {
            return false;
        }
        String role = normalizeRole(server.getRole());
        return "builder".equals(role) || "both".equals(role);
    }

    /**
     * Whether the given ID is the built-in platform-host record
     */
    public boolean isLocal(Long id) {
        DeployServer server = id == null ? null : deployServerRepository.selectById(id);
        return isLocal(server);
    }

    /**
     * Whether a server can be a deploy target (must exist and be enabled; role target/both, same
     * criteria as the build check). Default deploy targets and auto-trigger chains validate with
     * these criteria; a dangling ID makes tasks fail silently
     */
    public boolean isTargetable(Long id) {
        DeployServer server = id == null ? null : deployServerRepository.selectById(id);
        if (server == null || server.getStatus() == null || server.getStatus() != 1) {
            return false;
        }
        String role = normalizeRole(server.getRole());
        return "target".equals(role) || "both".equals(role);
    }

    /**
     * Fetches the built-in platform-host record (guaranteed by the upgrade script; null when missing,
     * callers fall back to the NULL=local semantics)
     */
    public DeployServer findLocal() {
        return deployServerRepository.selectOne(new LambdaQueryWrapper<DeployServer>().eq(DeployServer::getIsLocal, 1));
    }

    /**
     * Detects platform-host info (hostname/OS/candidate site-local IPs) for the add drawer's
     * "platform host" type. Candidate IPs do not distinguish physical/virtual NICs (Windows virtual
     * adapter addresses are listed too, for the user to pick).
     */
    public LocalDetectResp detectLocal() {
        List<String> ips = new ArrayList<>();
        try {
            Set<String> seen = new LinkedHashSet<>();
            for (NetworkInterface nif : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!nif.isUp() || nif.isLoopback()) {
                    continue;
                }
                for (InetAddress addr : Collections.list(nif.getInetAddresses())) {
                    if (addr instanceof Inet4Address && !addr.isLoopbackAddress()) {
                        seen.add(addr.getHostAddress());
                    }
                }
            }
            // Site-local addresses (10.x / 172.16-31.x / 192.168.x) first, the rest lexicographically
            ips = seen.stream()
                    .sorted(Comparator
                            .comparing((String ip) -> isSiteLocal(ip) ? 0 : 1)
                            .thenComparing(Comparator.naturalOrder()))
                    .toList();
        } catch (Exception e) {
            log.warn("Failed to enumerate local network interfaces", e);
        }
        return LocalDetectResp.builder()
                .hostname(hostname())
                .os(System.getProperty("os.name"))
                .ips(ips)
                .exists(findLocal() != null)
                .inContainer(ContainerDetector.isInContainer())
                .build();
    }

    /**
     * Adds the platform-host record from the UI (host picked by the user from detection candidates):
     * SSH connection info/credential are built-in placeholders, never used for SSH; on success,
     * services without a build machine are explicitly pointed at the local host (idempotent)
     */
    public ServerResp addLocal(LocalServerReq req) {
        if (findLocal() != null) {
            throw new IllegalArgumentException("The platform-host record already exists and cannot be added again");
        }
        String name = req.getName().trim();
        if (deployServerRepository.findByName(name) != null) {
            throw new IllegalArgumentException("Server name already exists: " + name);
        }
        DeployServer server = new DeployServer();
        server.setName(name);
        server.setHost(req.getHost().trim());
        server.setSshPort(22);
        server.setSshUser("local");
        server.setAuthType("password");
        server.setRole(StringUtils.hasText(req.getRole()) ? normalizeRole(req.getRole()) : "builder");
        server.setEnvId(req.getEnvId());
        server.setGitProxy(normalizeProxy(req.getGitProxy()));
        server.setIsLocal(1);
        server.setCredential("");
        server.setRemark(buildLocalRemark(req.getRemark()));
        server.setStatus(req.getStatus() == null ? 1 : req.getStatus());
        deployServerRepository.insert(server);
        int migrated = deployServiceRepository.updateNullBuildServerToLocal(server.getId());
        log.info("Added the platform-host record from the UI: {} ({}), migrated {} services without a build machine", name, server.getHost(), migrated);
        return convertToResp(server);
    }

    /**
     * Re-discovers the platform host (host/detection info goes stale after env changes): updates the
     * record's host and refreshes the auto-detected section of the remark, effective only on the
     * built-in local record; the host is picked by the user from the front end's re-detection candidates
     */
    public ServerResp rediscover(LocalRediscoverReq req) {
        DeployServer server = requireServer(req.getId());
        if (!isLocal(server)) {
            throw new IllegalArgumentException("Only the platform-host record supports re-discovery");
        }
        String host = req.getHost().trim();
        String oldHost = server.getHost();
        server.setHost(host);
        server.setRemark(buildLocalRemark(stripLocalProbe(server.getRemark())));
        deployServerRepository.updateById(server);
        log.info("Re-discovered the platform-host record: {} {} -> {}", server.getName(), oldHost, host);
        return convertToResp(server);
    }

    private String hostname() {
        try {
            return InetAddress.getLocalHost().getHostName();
        } catch (UnknownHostException e) {
            return "unknown";
        }
    }

    private boolean isSiteLocal(String ip) {
        String[] parts = ip.split("\\.");
        if (parts.length != 4) {
            return false;
        }
        if ("10".equals(parts[0]) || "192.168".equals(parts[0] + "." + parts[1])) {
            return true;
        }
        try {
            return "172".equals(parts[0])
                    && Integer.parseInt(parts[1]) >= 16 && Integer.parseInt(parts[1]) <= 31;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Local remark: user remark first, probe info as fallback (probe info only when no user remark)
     */
    private String buildLocalRemark(String userRemark) {
        String probe = "Auto-detected: hostname " + hostname() + ", OS " + System.getProperty("os.name")
                + (ContainerDetector.isInContainer() ? ", running in a container" : "");
        if (!StringUtils.hasText(userRemark)) {
            return probe;
        }
        String text = userRemark.trim();
        String merged = text + "; " + probe;
        return merged.length() <= 255 ? merged : text;
    }

    /**
     * Strips the auto-detected section from the remark (rebuilt by buildLocalRemark after re-discovery):
     * compatible with both "probe info only" and "user remark; probe info" forms
     */
    private String stripLocalProbe(String remark) {
        if (!StringUtils.hasText(remark)) {
            return "";
        }
        String text = remark.trim();
        if (text.startsWith("Auto-detected: ")) {
            return "";
        }
        int idx = text.indexOf("; Auto-detected: ");
        return idx >= 0 ? text.substring(0, idx) : text;
    }

    private boolean isLocal(DeployServer server) {
        return server != null && server.getIsLocal() != null && server.getIsLocal() == 1;
    }

    /**
     * Proxy normalization: blank becomes null ("direct connection"), a trailing slash is dropped so the
     * value handed to {@code git -c http.proxy=} stays the canonical {@code http://host:port}
     */
    private String normalizeProxy(String proxy) {
        if (!StringUtils.hasText(proxy)) {
            return null;
        }
        String value = proxy.trim();
        while (value.endsWith("/")) {
            value = value.substring(0, value.length() - 1);
        }
        return value.isEmpty() ? null : value;
    }

    /**
     * Role normalization: empty/invalid values become target (legacy-data compatibility)
     */
    private String normalizeRole(String role) {
        if (!StringUtils.hasText(role)) {
            return "target";
        }
        String value = role.trim();
        return switch (value) {
            case "target", "builder", "both" -> value;
            default -> "target";
        };
    }

    /**
     * The owning env must exist: a dangling envId drops the server into a nonexistent group, breaking
     * env-dimension stats, filters, and freeze-window/approval inheritance, with no UI to fix it
     */
    private Long validatedEnvId(Long envId) {
        if (envId == null) {
            return null;
        }
        if (deployEnvRepository.selectById(envId) == null) {
            throw new IllegalArgumentException("Environment not found: " + envId);
        }
        return envId;
    }

    /** Name of the owning env (null when unassigned) */
    private String envNameOf(Long envId) {
        if (envId == null) {
            return null;
        }
        DeployEnv env = deployEnvRepository.selectById(envId);
        return env == null ? null : env.getName();
    }

    private DeployServer requireServer(Long id) {
        DeployServer server = deployServerRepository.selectById(id);
        if (server == null) {
            throw new IllegalArgumentException("Server not found");
        }
        return server;
    }

    private ServerResp convertToResp(DeployServer server) {
        return ServerResp.builder()
                .id(server.getId())
                .name(server.getName())
                .host(server.getHost())
                .sshPort(server.getSshPort())
                .sshUser(server.getSshUser())
                .authType(server.getAuthType())
                .role(normalizeRole(server.getRole()))
                .isLocal(server.getIsLocal() == null ? 0 : server.getIsLocal())
                .envId(server.getEnvId())
                .envName(envNameOf(server.getEnvId()))
                .gitProxy(server.getGitProxy())
                .credentialMasked(credentialCipher.mask(server.getCredential()))
                .remark(server.getRemark())
                .status(server.getStatus())
                .createdAt(server.getCreatedAt() == null ? null : server.getCreatedAt().format(FORMATTER))
                .updatedAt(server.getUpdatedAt() == null ? null : server.getUpdatedAt().format(FORMATTER))
                .build();
    }

    /**
     * Server config + credential plaintext (internal to the deploy execution chain, never exposed)
     */
    public record ServerWithCredential(DeployServer server, String plainCredential) {
    }
}
