package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.credential.service.CredentialManager;
import com.dockyard.server.module.credential.service.CredentialResolver;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;

/**
 * Registry login step: docker login
 * <p>
 * scope controls where to log in: local (default, build machine, for push/pull) / remote (target
 * servers only) / both. Without a dedicated build machine, local means the platform host.
 * The password is fed via stdin (--password-stdin) so it appears neither in the command line
 * nor in logs.
 */
@Component
public class DockerLoginStep extends AbstractStepExecutor {

    private final CredentialResolver credentialResolver;

    public DockerLoginStep(CredentialCipher cipher,
                           CredentialResolver credentialResolver) {
        super(cipher);
        this.credentialResolver = credentialResolver;
    }

    @Override
    public String type() {
        return "docker_login";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String registry = StepVariableResolver.resolve(config.strOrNull("registry"), ctx);
        CommandValidator.checkedToken(registry, "registry address");
        String scope = config.strOrNull("scope");
        if (scope == null || scope.isBlank()) {
            scope = "local";
        }
        if (!"local".equals(scope) && !"remote".equals(scope) && !"both".equals(scope)) {
            throw new IllegalArgumentException("Invalid login scope (local/remote/both): " + scope);
        }
        // Prefer the credential vault reference (credential name); otherwise use inline config
        String credentialName = config.strOrNull("credential");
        String username;
        String password;
        if (credentialName != null) {
            CredentialManager.CredentialValue value = credentialResolver.resolve(credentialName);
            username = value.username();
            password = value.secret();
            if (username == null || username.isBlank()) {
                throw new IllegalArgumentException("Credential [" + credentialName + "] has no username configured, not suitable for docker_login");
            }
        } else {
            username = StepVariableResolver.resolve(config.strOrNull("username"), ctx);
            password = decryptSecret(config.strOrNull("password"));
        }
        CommandValidator.checkedToken(username, "registry username");

        String command = "docker login " + registry + " --username " + username + " --password-stdin";
        String display = "docker login " + registry + " --username " + username + " --password-stdin (password piped via stdin)";
        // Trailing newline for line-based readers; --password-stdin strips it
        byte[] stdin = (password + "\n").getBytes(StandardCharsets.UTF_8);

        if ("local".equals(scope) || "both".equals(scope)) {
            sink.append(">>> Login registry (" + ctx.buildLocation() + ") " + registry);
            runCommandWithInput(ctx.buildRunner(), sink, command, stdin, display, ctx.buildLocation());
        }
        if ("remote".equals(scope) || "both".equals(scope)) {
            sink.append(">>> Login registry (target server) " + registry);
            runCommandWithInput(ctx.remoteRunner(), sink, command, stdin, display, targetLocation(ctx));
        }
    }
}
