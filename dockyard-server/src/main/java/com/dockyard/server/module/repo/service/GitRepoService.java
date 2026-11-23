package com.dockyard.server.module.repo.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.module.credential.service.CredentialResolver;
import com.dockyard.server.module.deploy.step.StepVariableResolver;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import lombok.extern.slf4j.Slf4j;
import org.eclipse.jgit.api.Git;
import org.eclipse.jgit.api.LsRemoteCommand;
import org.eclipse.jgit.api.errors.GitAPIException;
import org.eclipse.jgit.diff.DiffFormatter;
import org.eclipse.jgit.lib.ObjectId;
import org.eclipse.jgit.lib.Ref;
import org.eclipse.jgit.lib.Repository;
import org.eclipse.jgit.transport.CredentialsProvider;
import org.eclipse.jgit.transport.RefSpec;
import org.eclipse.jgit.transport.UsernamePasswordCredentialsProvider;
import org.springframework.stereotype.Service;

import com.dockyard.server.module.service.repository.DeployServiceRepository;

import java.io.ByteArrayOutputStream;
import java.io.File;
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

    private final DeployServiceRepository serviceRepository;
    private final CredentialResolver credentialResolver;
    private final CredentialCipher cipher;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final ConcurrentHashMap<Long, Object> locks = new ConcurrentHashMap<>();

    public GitRepoService(DeployServiceRepository serviceRepository,
                          CredentialResolver credentialResolver,
                          CredentialCipher cipher) {
        this.serviceRepository = serviceRepository;
        this.credentialResolver = credentialResolver;
        this.cipher = cipher;
    }

    /** git_checkout step config (from the service's pipeline) */
    private record RepoConfig(String repoUrl, String token, String defaultBranch) { }

    /**
     * Branch and tag lists (ls-remote queries the remote directly)
     */
    public Map<String, Object> refs(Long serviceId) {
        RepoConfig config = repoConfigOf(serviceId);
        CredentialsProvider credentials = credentialsProvider(config.token());
        LsRemoteCommand cmd = Git.lsRemoteRepository()
                .setRemote(config.repoUrl())
                .setHeads(true)
                .setTags(true)
                .setTimeout(30);
        if (credentials != null) {
            cmd.setCredentialsProvider(credentials);
        }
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
                Git.cloneRepository()
                        .setURI(config.repoUrl())
                        .setBare(true)
                        .setDirectory(dir)
                        .setCloneAllBranches(true)
                        .setCredentialsProvider(credentials)
                        .setTimeout(120)
                        .call()
                        .close();
            } else {
                Git git = Git.open(dir);
                try {
                    git.fetch()
                            .setRemote("origin")
                            .setRefSpecs(new RefSpec("+refs/heads/*:refs/heads/*"),
                                    new RefSpec("+refs/tags/*:refs/tags/*"))
                            .setForceUpdate(true)
                            .setCredentialsProvider(credentials)
                            .setTimeout(120)
                            .call();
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
