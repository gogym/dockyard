package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Custom script step: runs inline commands one by one
 * <p>
 * where controls the execution location: local (default, platform host, kept for legacy data) / build (build machine) / target (target server)
 */
@Component
public class ScriptStep extends AbstractStepExecutor {

    public ScriptStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "script";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String workDir = config.strOrNull("workDir") == null ? null
                : resolvePath(config.strOrNull("workDir"), ctx, "working directory");
        String where = config.strOrNull("where");
        CommandRunner runner = runnerOf(ctx, where);
        String whereLabel = "target".equals(where) ? "target server"
                : ("build".equals(where) ? ctx.buildLocation() : "platform host");
        // Include the execution user in the failure location so permission errors point straight at the machine
        String failureLocation = "target".equals(where) ? targetLocation(ctx) : whereLabel;
        List<String> commands = config.strList("commands");
        if (commands.isEmpty()) {
            throw new IllegalArgumentException("Step [" + step.getName() + "] has no commands configured");
        }
        // The working directory is applied via a cd command prefix (all three channels are bare runners without workDir); the remote shell is unknown, so syntax follows the path form
        boolean remote = "target".equals(where) || ("build".equals(where) && ctx.isRemoteBuild());
        String prefix = workDir == null ? "" : changeDirPrefix(workDir, remote);
        int total = commands.size();
        int index = 0;
        for (String raw : commands) {
            index++;
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String command = StepVariableResolver.resolve(raw.trim(), ctx);
            sink.append("");
            sink.append(">>> [" + index + "/" + total + "] (" + whereLabel + ")$ "
                    + (workDir == null ? command : "(cd " + LocalShell.quote(workDir) + ") " + command));
            runChecked(runner, sink, prefix + command, failureLocation);
        }
    }
}
