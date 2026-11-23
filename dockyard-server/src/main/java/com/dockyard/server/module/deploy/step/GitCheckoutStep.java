package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.credential.service.CredentialResolver;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

/**
 * Git checkout step: clone / update source code in the host-machine workspace (local build machine, not target servers)
 * <p>
 * Private repositories support embedding a token into the https URL (stored encrypted, masked in logs)
 */
@Component
public class GitCheckoutStep extends AbstractStepExecutor {

    private final CredentialResolver credentialResolver;

    public GitCheckoutStep(CredentialCipher cipher, CredentialResolver credentialResolver) {
        super(cipher);
        this.credentialResolver = credentialResolver;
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

        String command = checkoutCommand(workspace, branch, effectiveUrl);
        // Display command hides the token
        String display = checkoutCommand(workspace, branch, displayUrl);
        sink.append(">>> Checkout source (" + ctx.buildLocation() + ", " + displayUrl + " @ " + branch + ")");
        runBuild(ctx, sink, command, display);
    }

    /**
     * Builds the checkout command, branching on the workspace path form:
     * <ul>
     *   <li>Linux/macOS (POSIX absolute path): bash semantics {@code mkdir -p ... && (if [ -d .git ]; then ...; fi)}</li>
     *   <li>Windows (drive-letter path, e.g. D:\build\ws): cmd syntax {@code if not exist ... mkdir ... && cd /d ...}
     *       (Windows OpenSSH defaults to cmd; forward slashes are normalized to backslashes)</li>
     * </ul>
     * The command and display versions differ only in the repository URL (masked for display) and share one builder
     */
    static String checkoutCommand(String workspace, String branch, String repoUrl) {
        String ws = workspace.trim();
        if (LocalShell.isWindowsStylePath(ws)) {
            String winWs = LocalShell.cmdQuote(ws.replace('/', '\\'));
            return "if not exist " + winWs + " mkdir " + winWs + " && cd /d " + winWs
                    + " && (if exist .git (git fetch --all && git checkout " + branch
                    + " && git reset --hard origin/" + branch
                    + ") else (git clone --branch " + branch + " " + LocalShell.cmdQuote(repoUrl) + " .))";
        }
        // After token embedding the URL may contain shell metacharacters (& %) and the workspace path may contain spaces; both must be quoted before concatenation
        String wsArg = LocalShell.posixQuote(ws);
        String urlArg = LocalShell.posixQuote(repoUrl);
        return "mkdir -p " + wsArg + " && cd " + wsArg
                + " && (if [ -d .git ]; then git fetch --all && git checkout " + branch
                + " && git reset --hard origin/" + branch
                + "; else git clone --branch " + branch + " " + urlArg + " .; fi)";
    }
}
