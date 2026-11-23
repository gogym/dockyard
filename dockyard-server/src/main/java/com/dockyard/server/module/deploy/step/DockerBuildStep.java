package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;

/**
 * Docker build step: docker build (builds on the host machine; tag defaults to ${DEPLOY_TAG})
 */
@Component
public class DockerBuildStep extends AbstractStepExecutor {

    public DockerBuildStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "docker_build";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String contextDir = resolvePath(config.strOrNull("contextDir"), ctx, "build context directory");
        String dockerfile = config.strOrNull("dockerfile");
        String dockerfileContent = config.str("dockerfileContent");
        StepVariableResolver.validateRelativePath(dockerfile, "Dockerfile path");
        String image = StepVariableResolver.resolve(config.strOrNull("imageName"), ctx);
        StepVariableResolver.validateImageName(image, "image name");

        // Inline content takes precedence: when non-empty, build with docker build -f -
        // (Dockerfile piped via stdin) - no temp files, works on both local and remote build
        // machines; otherwise use the in-repo relative path via -f
        boolean inline = dockerfileContent != null && !dockerfileContent.isBlank();
        StringBuilder command = new StringBuilder("cd ").append(LocalShell.quote(contextDir))
                .append(" && docker build");
        if (inline) {
            command.append(" -f -");
        } else if (dockerfile != null && !dockerfile.isBlank()) {
            command.append(" -f ").append(dockerfile);
        }
        if (config.map().get("buildArgs") instanceof Map<?, ?> buildArgs) {
            for (Map.Entry<?, ?> entry : buildArgs.entrySet()) {
                String key = String.valueOf(entry.getKey());
                String value = StepVariableResolver.resolve(String.valueOf(entry.getValue()), ctx);
                CommandValidator.checkedToken(key, "build-arg name");
                CommandValidator.checkedToken(value, "build-arg value");
                command.append(" --build-arg ").append(key).append("=").append(value);
            }
        }
        command.append(" -t ").append(image).append(" .");
        sink.append(">>> Build image (" + ctx.buildLocation() + ") " + image
                + (inline ? " (inline Dockerfile)" : ""));
        byte[] dockerfileInput = inline
                ? StepVariableResolver.resolve(dockerfileContent, ctx).getBytes(StandardCharsets.UTF_8)
                : null;
        runBuild(ctx, sink, command.toString(), null, dockerfileInput);
    }
}
