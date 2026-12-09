package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.credential.service.CredentialResolver;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.CommandLogMask;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import com.dockyard.server.domain.entity.DeployServer;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Git checkout step: clone / update source code in the host-machine workspace (local build machine, not target servers)
 * <p>
 * Private repositories support embedding a token into the https URL (stored encrypted, masked in logs)
 * <p>
 * Reachability: GitHub is often unreachable from the build machine, so the machine's own proxy
 * ({@code t_deploy_server.git_proxy}) is passed to git per invocation ({@code -c http.proxy=...}); it never
 * lands in the workspace config, which a shared build machine would leak to other tasks
 */
@Component
public class GitCheckoutStep extends AbstractStepExecutor {

    private final CredentialResolver credentialResolver;
    private final DeployServerManager serverManager;

    public GitCheckoutStep(CredentialCipher cipher, CredentialResolver credentialResolver,
                           DeployServerManager serverManager) {
        super(cipher);
        this.credentialResolver = credentialResolver;
        this.serverManager = serverManager;
    }

    @Override
    public String type() {
        return "git_checkout";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String workspace = resolvePath(config.strOrNull("workspace"), ctx, "workspace directory");
        String branch = StepVariableResolver.resolve(config.strOrNull("branch"), ctx);
        CommandValidator.checkedToken(branch, "branch");
        String repoUrl = StepVariableResolver.resolve(config.strOrNull("repoUrl"), ctx);
        StepVariableResolver.validateGitUrl(repoUrl, "repository URL");

        // Prefer the credential vault reference (credential name); otherwise use the inline enc: encrypted token
        String credentialName = config.strOrNull("credential");
        String token = credentialName != null
                ? credentialResolver.resolve(credentialName).secret()
                : decryptSecret(config.strOrNull("token"));
        String effectiveUrl = StepVariableResolver.embedToken(repoUrl, token);
        // Display URL masks the token-embedded URL so credentials never appear in plain text
        String displayUrl = StepVariableResolver.maskToken(effectiveUrl, token);
        String proxy = resolveProxy(ctx);
        if (proxy != null) {
            // Backstop for values saved before the field rule existed: the string goes into a shell command.
            // Authenticated proxies are supported, so only the command handed to the shell keeps the
            // credentials - every line the task log can show uses the masked form
            CommandValidator.validateProxyUrl(proxy, "proxy");
        }
        String shownProxy = proxy == null ? null : CommandLogMask.mask(proxy);
        if (proxy != null && isLocalHost(urlHost(effectiveUrl))) {
            // A proxy meant for the public internet breaks an in-house GitLab/Gitea on a private address,
            // so it is skipped there (same boundary as the platform's own non-proxy list)
            sink.append(header(ctx, displayUrl, branch) + " [proxy " + shownProxy + " skipped: "
                    + urlHost(effectiveUrl) + " is a local address]");
            proxy = null;
            shownProxy = null;
        } else {
            sink.append(header(ctx, displayUrl, branch)
                    + (shownProxy == null ? "" : " [via proxy " + shownProxy + "]"));
        }
        // Opt-in workspace hygiene: after checkout, drop untracked files so stale artifacts
        // (e.g. leftover .js emitted next to .ts by an earlier local build) cannot shadow the
        // freshly checked-out sources and get compiled instead of them
        boolean clean = config.bool("clean", false);
        runBuild(ctx, sink,
                checkoutCommand(workspace, branch, effectiveUrl, proxy, clean),
                checkoutCommand(workspace, branch, displayUrl, shownProxy, clean));
    }

    /** The log line announcing where the checkout runs and against which (masked) URL */
    private static String header(StepContext ctx, String displayUrl, String branch) {
        return ">>> Checkout source (" + ctx.buildLocation() + ", " + displayUrl + " @ " + branch + ")";
    }

    /** Repository host from an https/git URL or the scp-like {@code git@host:path} form (null when unparsable) */
    private static String urlHost(String url) {
        try {
            if (url.startsWith("http://") || url.startsWith("https://")
                    || url.startsWith("git://") || url.startsWith("ssh://")) {
                return java.net.URI.create(url).getHost();
            }
            int at = url.indexOf('@');
            int colon = url.indexOf(':', at + 1);
            return at >= 0 && colon > at ? url.substring(at + 1, colon) : null;
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    /** Loopback / private ranges (10/8, 172.16/12, 192.168/16, link-local) and {@code localhost} */
    private static boolean isLocalHost(String host) {
        if (host == null) {
            return false;
        }
        String h = host.toLowerCase();
        if (h.equals("localhost") || h.equals("::1") || h.startsWith("127.") || h.startsWith("169.254.")
                || h.startsWith("10.") || h.startsWith("192.168.")) {
            return true;
        }
        if (!h.startsWith("172.")) {
            return false;
        }
        // 172.16.0.0/12: the second octet must be 16-31
        int end = h.indexOf('.', 4);
        try {
            int second = Integer.parseInt(end > 0 ? h.substring(4, end) : h.substring(4));
            return second >= 16 && second <= 31;
        } catch (NumberFormatException e) {
            return false;
        }
    }

    /**
     * Proxy of the machine that actually runs git: the build machine's own field when one is configured,
     * the platform-host record's when the build runs locally. Never borrowed across machines - a proxy
     * address (especially {@code 127.0.0.1}) only means something on the box opening the connection
     */
    private String resolveProxy(StepContext ctx) {
        DeployServer build = ctx.buildServer();
        if (build != null) {
            return blankToNull(build.getGitProxy());
        }
        DeployServer local = serverManager.findLocal();
        return local == null ? null : blankToNull(local.getGitProxy());
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * {@code git -c} options for the fetch (the only network operation here):
     * <ul>
     *   <li>the machine's proxy, passed per invocation so nothing persists in the workspace</li>
     *   <li>a stall guard: GitHub (and a half-open proxy) can accept the connection and then send nothing,
     *       which without these leaves the task hanging until the global timeout with an empty log</li>
     * </ul>
     */
    private static String fetchOptions(String proxy, boolean windows) {
        List<String> settings = new ArrayList<>();
        if (proxy != null) {
            settings.add("http.proxy=" + proxy);
            settings.add("https.proxy=" + proxy);
        }
        settings.add("http.lowSpeedLimit=1000");
        settings.add("http.lowSpeedTime=30");
        StringBuilder options = new StringBuilder();
        for (String setting : settings) {
            options.append(" -c ").append(windows ? LocalShell.cmdQuote(setting) : LocalShell.posixQuote(setting));
        }
        return options.toString();
    }

    /**
     * Builds an idempotent checkout command, branching on the workspace path form:
     * <ul>
     *   <li>Linux/macOS (POSIX absolute path): bash semantics {@code mkdir -p ... && cd ... && git init ...}</li>
     *   <li>Windows (drive-letter path, e.g. D:\build\ws): cmd syntax {@code if not exist ... mkdir ... && cd /d ...}
     *       (Windows OpenSSH defaults to cmd; forward slashes are normalized to backslashes)</li>
     * </ul>
     * The command and display versions differ only in the repository URL (masked for display) and share one builder
     * <p>
     * Uses {@code git init + remote add/set-url + fetch + checkout -B FETCH_HEAD} instead of {@code git clone .}:
     * a plain clone into an existing directory fails with "destination path '.' already exists and is not an
     * empty directory" whenever the workspace is left non-empty but not a valid git repo (interrupted prior clone,
     * build artifacts dropped in the root, or a {@code .git} file instead of a directory). The idempotent sequence
     * tolerates all three states—empty dir, existing repo, non-empty non-repo—while still downloading incrementally
     * <p>
     * The trailing {@code git log -1 --oneline} is the only visible output of an otherwise fully-quiet step
     * (init/fetch/checkout all run with {@code -q}): it prints the commit the workspace actually landed on, so a
     * deploy log can prove which revision was pulled instead of leaving "did it fetch the latest?" undeterminable
     */
    static String checkoutCommand(String workspace, String branch, String repoUrl) {
        return checkoutCommand(workspace, branch, repoUrl, null, false);
    }

    /**
     * Same as above with the executing machine's proxy (null = direct connection)
     */
    static String checkoutCommand(String workspace, String branch, String repoUrl, String proxy) {
        return checkoutCommand(workspace, branch, repoUrl, proxy, false);
    }

    /**
     * Same as above, optionally appending {@code git clean -ffd} after checkout.
     * <p>
     * The {@code clean} flag drives workspace hygiene: {@code git checkout -f -B} only overwrites
     * tracked paths and never removes untracked files, so stale untracked artifacts survive every
     * deploy and can shadow the real sources (Vite resolves {@code .js} ahead of {@code .ts}, so a
     * leftover {@code foo.js} wins over the edited {@code foo.ts} and the build emits old code).
     * {@code -ffd} removes untracked files and directories without {@code -x}, so {@code .gitignore}-
     * covered caches (node_modules / dist) are preserved; only the untracked-but-not-ignored debris
     * that pollutes the build context is cleared
     */
    static String checkoutCommand(String workspace, String branch, String repoUrl, String proxy, boolean clean) {
        String ws = workspace.trim();
        if (LocalShell.isWindowsStylePath(ws)) {
            String winWs = LocalShell.cmdQuote(ws.replace('/', '\\'));
            String winUrl = LocalShell.cmdQuote(repoUrl);
            String options = fetchOptions(proxy, true);
            return "if not exist " + winWs + " mkdir " + winWs + " && cd /d " + winWs
                    + " && git init -q"
                    + " && (git remote add origin " + winUrl + " || git remote set-url origin " + winUrl + ")"
                    + " && git" + options + " fetch -q origin " + branch
                    + " && git checkout -q -f -B " + branch + " FETCH_HEAD"
                    + (clean ? " && git clean -ffd" : "")
                    + " && git log -1 --oneline";
        }
        // After token embedding the URL may contain shell metacharacters (& %) and the workspace path may contain spaces; both must be quoted before concatenation
        String wsArg = LocalShell.posixQuote(ws);
        String urlArg = LocalShell.posixQuote(repoUrl);
        String options = fetchOptions(proxy, false);
        return "mkdir -p " + wsArg + " && cd " + wsArg
                + " && git init -q"
                + " && (git remote add origin " + urlArg + " || git remote set-url origin " + urlArg + ")"
                + " && git" + options + " fetch -q origin " + branch
                + " && git checkout -q -f -B " + branch + " FETCH_HEAD"
                + (clean ? " && git clean -ffd" : "")
                + " && git log -1 --oneline";
    }
}
