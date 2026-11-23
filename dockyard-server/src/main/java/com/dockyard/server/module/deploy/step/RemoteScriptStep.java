package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Remote script step (type=remote_script): runs script text on the target server (content
 * stored with the service config).
 * <p>
 * The script is written to a temp file on the target via stdin, avoiding command-line length
 * limits and quote-escaping issues; the temp file is removed afterwards and the exit code is
 * preserved on failure. Suitable for running legacy scripts such as deploy-from-registry.sh.
 */
@Component
public class RemoteScriptStep extends AbstractStepExecutor {

    public RemoteScriptStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "remote_script";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        List<String> commands = config.strList("commands").stream()
                .filter(raw -> raw != null && !raw.isBlank())
                .toList();
        if (commands.isEmpty()) {
            throw new IllegalArgumentException("Step [" + step.getName() + "] has no script commands configured");
        }
        String workDir = config.strOrNull("workDir") == null
                ? null : resolvePath(config.strOrNull("workDir"), ctx, "work dir");

        // Compose the script after variable substitution (set -e aborts on the first failed command)
        StringBuilder script = new StringBuilder("set -e\n");
        int index = 0;
        for (String raw : commands) {
            index++;
            String command = StepVariableResolver.resolve(raw.trim(), ctx);
            sink.append(">>> [" + index + "/" + commands.size() + "] $ " + command);
            script.append(command).append('\n');
        }

        String remoteFile = "/tmp/dockyard-step-" + ctx.task().getId() + "-" + System.currentTimeMillis() + ".sh";
        StringBuilder remote = new StringBuilder()
                .append("cat > ").append(remoteFile)
                .append(" && chmod +x ").append(remoteFile).append(" && ");
        if (workDir != null) {
            // Switch the working directory inside the script so a failed cd still yields a non-zero exit
            script.insert("set -e\n".length(), "cd " + LocalShell.posixQuote(workDir) + "\n");
        }
        remote.append("bash ").append(remoteFile)
                .append("; rc=$?; rm -f ").append(remoteFile).append("; exit $rc");

        sink.append(">>> Running script remotely (target server" + (workDir == null ? "" : ", dir " + workDir) + ")");
        runCommandWithInput(ctx.remoteRunner(), sink, remote.toString(),
                script.toString().getBytes(StandardCharsets.UTF_8),
                "bash " + remoteFile + " (script piped via stdin)", targetLocation(ctx));
    }
}
