package com.dockyard.server.module.repo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.module.credential.service.CredentialResolver;
import com.dockyard.server.module.deploy.step.StepVariableResolver;
import com.dockyard.server.module.server.service.PlatformProxyResolver;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.LsRemoteCommand;
import org.eclipse.jgit.api.TransportCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.TransportHttp;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.eclipse.jgit.transport.http.HttpConnection;
import org.eclipse.jgit.transport.http.JDKHttpConnectionFactory;
import org.springframework.stereotype.Service;

import com.dockyard.server.module.service.repository.DeployServiceRepository;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.net.Proxy;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Read-only source repo service (JGit-based):
 * <ul>
 *   <li>Repo source: the git_checkout step's repoUrl/credential config in a service's pipeline; credentials
 *       reuse the credential store</li>
 *   <li>Branches/tags: ls-remote queries the remote directly, nothing written to disk</li>
 *   <li>Commit history/diff: a per-service bare mirror clone (~/.dockyard/git-cache/&lt;serviceId&gt;.git),
 *       fetched to refresh before reads</li>
 *   <li>Security: strict ref/sha whitelist validation; the token lives only in the credentials provider,
 *       logs and exceptions stay sanitized throughout</li>
 * </ul>
 */
@Slf4j
@Service
public class GitRepoService {

    private static final DateTimeFormatter LOG_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    /** ref/sha whitelist: alphanumerics and _ . - / (covers feature/x branch names and full sha40) */
    private static final Pattern SAFE_REF = Pattern.compile("^[a-zA-Z0-9._/-]{1,200}$");
    private static final String EMPTY_TREE_SHA = "4b825dc642cb6eb9a060e54bf8d69288fbee4904";
    /** Per-diff output cap (chars), preventing huge commits from dragging the frontend down */
    private static final int MAX_DIFF_CHARS = 200_000;
    private static final int MAX_COMMIT_MESSAGE = 2000;
    /**
     * Branch/tag list cache TTL. The dropdown asked the remote again on every dialog open, each one a full
     * round trip to GitHub; 10 seconds absorbs those repeats while staying short enough that a branch
     * pushed a moment ago shows up without a manual refresh
     */
    private static final long REFS_CACHE_TTL_MILLIS = 10_000L;
    /**
     * ls-remote timeout. 30 seconds of spinner is indistinguishable from a hung request: on an unreachable
     * repo the dropdown now reports the failure after 8 seconds instead of hanging
     */
    private static final int LS_REMOTE_TIMEOUT_SECONDS = 8;
    /** Cache entry guard (a long-lived process must not accumulate every service it ever listed) */
    private static final int REFS_CACHE_MAX_ENTRIES = 256;

    private final DeployServiceRepository serviceRepository;
    private final CredentialResolver credentialResolver;
    private final CredentialCipher cipher;
    private final PlatformProxyResolver proxyResolver;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ConcurrentHashMap<Long, Object> locks = new ConcurrentHashMap<>();
    /** serviceId -> branch/tag listing (read-mostly, refreshed on expiry; see {@link #refs(Long, boolean)}) */
    private final ConcurrentHashMap<Long, RefsCache> refsCache = new ConcurrentHashMap<>();

    public GitRepoService(DeployServiceRepository serviceRepository,
                          CredentialResolver credentialResolver,
                          CredentialCipher cipher,
                          PlatformProxyResolver proxyResolver) {
        this.serviceRepository = serviceRepository;
        this.credentialResolver = credentialResolver;
        this.cipher = cipher;
        this.proxyResolver = proxyResolver;
    }

    /** git_checkout step config (from the service's pipeline) */
    record RepoConfig(String repoUrl, String token, String defaultBranch) { }

    /** Cached listing plus the deadline after which the remote is asked again */
    private record RefsCache(Map<String, Object> result, long expiresAt) { }

    /**
     * Branch and tag list (ls-remote against the remote), served from cache inside the TTL
     */
    public Map<String, Object> refs(Long serviceId) {
        return refs(serviceId, false);
    }

    /**
     * Same with {@code force}, which skips the cache (an explicit refresh must not wait for expiry)
     */
    public Map<String, Object> refs(Long serviceId, boolean force) {
        long now = System.currentTimeMillis();
        RefsCache cached = refsCache.get(serviceId);
        if (cached != null && !force && cached.expiresAt() > now) {
            return cached.result();
        }
        // Re-reads on failure by design: an exception never reaches the cache, so a repo that was
        // unreachable stays retryable immediately instead of showing as empty for the whole TTL
        Map<String, Object> result = fetchRefs(repoConfigOf(serviceId));
        // No per-service lock here on purpose: {@code locks} serializes mirror clones/fetches, and waiting
        // behind a 120-second clone would make the dropdown worse than the duplicated round trip it prevents
        if (refsCache.size() >= REFS_CACHE_MAX_ENTRIES) {
            refsCache.entrySet().removeIf(e -> e.getValue().expiresAt() <= now);
        }
        if (refsCache.size() < REFS_CACHE_MAX_ENTRIES) {
            refsCache.put(serviceId, new RefsCache(result, now + REFS_CACHE_TTL_MILLIS));
        }
        return result;
    }

    /**
     * Branch and tag list (ls-remote queries the remote directly)
     */
    Map<String, Object> fetchRefs(RepoConfig config) {
        CredentialsProvider credentials = credentialsProvider(config.token());
        LsRemoteCommand cmd = Git.lsRemoteRepository()
                .setRemote(config.repoUrl())
                .setHeads(true)
                .setTags(true)
                .setTimeout(LS_REMOTE_TIMEOUT_SECONDS);
        if (credentials != null) {
            cmd.setCredentialsProvider(credentials);
        }
        applyProxy(cmd, config.repoUrl());
        List<Map<String, Object>> branches = new ArrayList<>();
        List<Map<String, Object>> tags = new ArrayList<>();
        try {
            for (Ref ref : cmd.call()) {
                String name = ref.getName();
                String shortName = name.startsWith("refs/heads/") ? name.substring("refs/heads/".length())
                        : name.startsWith("refs/tags/") ? name.substring("refs/tags/".length()) : name;
                Map<String, Object> item = new java.util.LinkedHashMap<>();
                item.put("name", shortName);
                item.put("commit", ref.getObjectId() == null ? null : ref.getObjectId().getName());
                if (name.startsWith("refs/tags/")) {
                    tags.add(item);
                } else {
                    branches.add(item);
                }
            }
        } catch (GitAPIException e) {
            throw new IllegalStateException("Failed to fetch branches/tags: " + rootMessage(e), e);
        }
        Map<String, Object> result = new java.util.LinkedHashMap<>();
        result.put("branches", branches);
        result.put("tags", tags);
        result.put("defaultBranch", config.defaultBranch());
        return result;
    }

    /**
     * Commit history (latest limit entries, resolved by ref)
     */
    public Map<String, Object> commits(Long serviceId, String ref, int limit) {
        String safeRef = checkedRef(ref);
        RepoConfig config = repoConfigOf(serviceId);
        String target = safeRef != null ? safeRef
                : (config.defaultBranch() != null && !config.defaultBranch().isBlank()
                        ? config.defaultBranch() : "HEAD");
        try (Git git = ensureRepo(serviceId, config)) {
            Repository repo = git.getRepository();
            ObjectId start = repo.resolve(target);
            if (start == null) {
                throw new IllegalArgumentException("Ref not found: " + target);
            }
            List<Map<String, Object>> commits = new ArrayList<>();
            Iterable<org.eclipse.jgit.revwalk.RevCommit> it = git.log().add(start).setMaxCount(limit).call();
            for (org.eclipse.jgit.revwalk.RevCommit c : it) {
                commits.add(commitItem(c));
            }
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("ref", target);
            result.put("head", start.getName());
            result.put("commits", commits);
            return result;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to fetch commit history: " + rootMessage(e), e);
        }
    }

    /**
     * Single commit detail: message plus changes vs its parent
     */
    public Map<String, Object> commitDetail(Long serviceId, String sha) {
        String safeSha = checkedRef(sha);
        try (Git git = ensureRepo(serviceId, repoConfigOf(serviceId))) {
            Repository repo = git.getRepository();
            ObjectId id = repo.resolve(safeSha);
            if (id == null) {
                throw new IllegalArgumentException("Commit not found: " + safeSha);
            }
            org.eclipse.jgit.revwalk.RevCommit commit = parseCommit(repo, id);
            Map<String, Object> result = commitItem(commit);
            result.put("parents", commit.getParentCount());
            result.put("diff", diffBetween(repo,
                    commit.getParentCount() > 0 ? commit.getParent(0).getId()
                            : ObjectId.fromString(EMPTY_TREE_SHA),
                    commit.getId()));
            return result;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to fetch the commit detail: " + rootMessage(e), e);
        }
    }

    /**
     * Changes between two commits/branches/tags
     */
    public Map<String, Object> diff(Long serviceId, String from, String to) {
        String safeFrom = checkedRef(from);
        String safeTo = checkedRef(to);
        try (Git git = ensureRepo(serviceId, repoConfigOf(serviceId))) {
            Repository repo = git.getRepository();
            ObjectId fromId = repo.resolve(safeFrom);
            ObjectId toId = repo.resolve(safeTo);
            if (fromId == null) {
                throw new IllegalArgumentException("Baseline ref not found: " + safeFrom);
            }
            if (toId == null) {
                throw new IllegalArgumentException("Target ref not found: " + safeTo);
            }
            Map<String, Object> result = new java.util.LinkedHashMap<>();
            result.put("from", fromId.getName());
            result.put("to", toId.getName());
            result.put("diff", diffBetween(repo, fromId, toId));
            return result;
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to fetch the diff: " + rootMessage(e), e);
        }
    }

    // ==================== Internals ====================

    /**
     * Parses the git_checkout step config (repoUrl / credential / default branch) from the service's pipeline
     */
    private RepoConfig repoConfigOf(Long serviceId) {
        DeployService service = serviceRepository.selectById(serviceId);
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + serviceId);
        }
        String steps = service.getPipelineSteps();
        if (steps == null || steps.isBlank()) {
            throw new IllegalArgumentException("Service [" + service.getName() + "] has no pipeline steps configured; no source repo to browse");
        }
        try {
            List<PipelineStepDef> defs = objectMapper.readValue(steps,
                    new TypeReference<List<PipelineStepDef>>() { });
            for (PipelineStepDef def : defs) {
                if (!"git_checkout".equals(def.getType()) || def.getConfig() == null) {
                    continue;
                }
                Object repoUrl = def.getConfig().get("repoUrl");
                if (repoUrl == null || String.valueOf(repoUrl).isBlank()) {
                    continue;
                }
                String token = null;
                Object credentialName = def.getConfig().get("credential");
                if (credentialName != null && !String.valueOf(credentialName).isBlank()) {
                    token = credentialResolver.resolve(String.valueOf(credentialName)).secret();
                } else {
                    Object enc = def.getConfig().get("token");
                    if (enc != null && !String.valueOf(enc).isBlank()) {
                        token = StepVariableResolver.decryptSecret(String.valueOf(enc), cipher);
                    }
                }
                Object branch = def.getConfig().get("branch");
                return new RepoConfig(String.valueOf(repoUrl), token,
                        branch == null ? null : String.valueOf(branch));
            }
            throw new IllegalArgumentException("Service [" + service.getName() + "] has no source-checkout step configured; no source repo to browse");
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse pipeline step config", e);
        }
    }

    /**
     * Bare mirror clone: fetches to update when present (tags force-updated), otherwise full clone;
     * serialized per service to avoid concurrent fetch conflicts
     */
    private Git ensureRepo(Long serviceId, RepoConfig config) throws Exception {
        Object lock = locks.computeIfAbsent(serviceId, k -> new Object());
        File dir = cacheDir(serviceId);
        CredentialsProvider credentials = credentialsProvider(config.token());
        synchronized (lock) {
            if (!dir.exists()) {
                File parent = dir.getParentFile();
                if (parent != null && !parent.exists() && !parent.mkdirs()) {
                    throw new IllegalStateException("Failed to create the cache dir: " + parent.getPath());
                }
                var clone = Git.cloneRepository()
                        .setURI(config.repoUrl())
                        .setBare(true)
                        .setDirectory(dir)
                        .setCloneAllBranches(true)
                        .setCredentialsProvider(credentials)
                        .setTimeout(120);
                applyProxy(clone, config.repoUrl());
                clone.call().close();
            } else {
                Git git = Git.open(dir);
                try {
                    var fetch = git.fetch()
                            .setRemote("origin")
                            .setRefSpecs(new RefSpec("+refs/heads/*:refs/heads/*"),
                                    new RefSpec("+refs/tags/*:refs/tags/*"))
                            .setForceUpdate(true)
                            .setCredentialsProvider(credentials)
                            .setTimeout(120);
                    applyProxy(fetch, config.repoUrl());
                    fetch.call();
                } finally {
                    git.close();
                }
            }
            return Git.open(dir);
        }
    }

    private File cacheDir(Long serviceId) {
        String home = System.getProperty("user.home");
        return new File(home + File.separator + ".dockyard" + File.separator + "git-cache"
                + File.separator + serviceId + ".git");
    }

    private CredentialsProvider credentialsProvider(String token) {
        return token == null || token.isBlank() ? null : new UsernamePasswordCredentialsProvider(token, "");
    }

    /**
     * Applies the platform-host proxy to a JGit command on a per-connection basis, independent of
     * process-global JVM proxy properties. The proxy is injected through a custom HTTP connection
     * factory (JGit computes its own proxy from the JVM ProxySelector, which we ignore); a null
     * route (no proxy / bypass / direct) leaves the command untouched.
     */
    private void applyProxy(TransportCommand<?, ?> cmd, String repoUrl) {
        PlatformProxyResolver.ProxyRoute route = proxyResolver.route(repoUrl);
        if (route == null) {
            return;
        }
        cmd.setTransportConfigCallback(transport -> {
            if (transport instanceof TransportHttp http) {
                http.setHttpConnectionFactory(new ProxyAwareHttpConnectionFactory(route));
            }
        });
    }

    /**
     * JGit HTTP connection factory that always opens through one fixed proxy, ignoring the proxy
     * JGit derives from the JVM default ProxySelector. Adds a pre-emptive {@code Proxy-Authorization}
     * header when the proxy is authenticated (the JDK Authenticator in {@code PlatformProxyResolver}
     * covers the HTTPS CONNECT challenge path). Extending {@code JDKHttpConnectionFactory} keeps
     * {@code HttpConnectionFactory2.newSession()} working so JGit still applies SSL-verify settings.
     */
    private static final class ProxyAwareHttpConnectionFactory extends JDKHttpConnectionFactory {
        private final Proxy proxy;
        private final String authHeader;

        ProxyAwareHttpConnectionFactory(PlatformProxyResolver.ProxyRoute route) {
            this.proxy = route.proxy();
            this.authHeader = route.preemptiveAuth();
        }

        @Override
        public HttpConnection create(URL url) throws IOException {
            return decorate(super.create(url, proxy));
        }

        @Override
        public HttpConnection create(URL url, Proxy ignored) throws IOException {
            return decorate(super.create(url, proxy));
        }

        private HttpConnection decorate(HttpConnection conn) {
            if (authHeader != null) {
                conn.setRequestProperty("Proxy-Authorization", authHeader);
            }
            return conn;
        }
    }

    private Map<String, Object> commitItem(org.eclipse.jgit.revwalk.RevCommit c) {
        Map<String, Object> item = new java.util.LinkedHashMap<>();
        String message = c.getFullMessage() == null ? "" : c.getFullMessage().trim();
        item.put("sha", c.getName());
        item.put("shortSha", c.abbreviate(8).name());
        item.put("author", c.getAuthorIdent() == null ? null : c.getAuthorIdent().getName());
        item.put("email", c.getAuthorIdent() == null ? null : c.getAuthorIdent().getEmailAddress());
        item.put("date", c.getAuthorIdent() == null ? null
                : LocalDateTime.ofInstant(
                        Instant.ofEpochSecond(c.getCommitTime()), ZoneId.systemDefault()).format(LOG_TIME));
        int newline = message.indexOf('\n');
        item.put("subject", newline > 0 ? message.substring(0, newline) : message);
        item.put("message", message.length() > MAX_COMMIT_MESSAGE
                ? message.substring(0, MAX_COMMIT_MESSAGE) + "\n...(truncated)" : message);
        return item;
    }

    private org.eclipse.jgit.revwalk.RevCommit parseCommit(Repository repo, ObjectId id) throws Exception {
        try (org.eclipse.jgit.revwalk.RevWalk walk = new org.eclipse.jgit.revwalk.RevWalk(repo)) {
            return walk.parseCommit(id);
        }
    }

    /**
     * Builds the unified diff patch text (a bare repo has no worktree, so two trees are compared directly)
     */
    private String diffBetween(Repository repo, ObjectId oldId, ObjectId newId) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (DiffFormatter formatter = new DiffFormatter(out)) {
            formatter.setRepository(repo);
            try (org.eclipse.jgit.revwalk.RevWalk walk = new org.eclipse.jgit.revwalk.RevWalk(repo)) {
                org.eclipse.jgit.revwalk.RevCommit oldCommit = walk.parseCommit(oldId);
                org.eclipse.jgit.revwalk.RevCommit newCommit = walk.parseCommit(newId);
                formatter.format(oldCommit.getTree(), newCommit.getTree());
            }
        }
        String patch = new String(out.toByteArray(), StandardCharsets.UTF_8);
        if (patch.length() > MAX_DIFF_CHARS) {
            patch = patch.substring(0, MAX_DIFF_CHARS) + "\n...(diff too large, truncated)";
        }
        return patch;
    }

    /** ref/sha whitelist validation (null/blank allowed, meaning the default branch) */
    private String checkedRef(String ref) {
        if (ref == null || ref.isBlank()) {
            return null;
        }
        if (!SAFE_REF.matcher(ref).matches() || ref.startsWith("/") || ref.endsWith("/")) {
            throw new IllegalArgumentException("Illegal ref: " + ref);
        }
        return ref;
    }

    private String rootMessage(Throwable e) {
        Throwable cur = e;
        while (cur.getCause() != null && cur.getCause() != cur) {
            cur = cur.getCause();
        }
        String msg = cur.getMessage();
        return msg == null ? cur.getClass().getSimpleName() : msg;
    }
}
