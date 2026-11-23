package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

/**
 * Push image step: docker push (pushed on the build host)
 */
@Component
public class DockerPushStep extends AbstractStepExecutor {

    public DockerPushStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "docker_push";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String image = StepVariableResolver.resolve(config.strOrNull("imageName"), ctx);
        StepVariableResolver.validateImageName(image, "image name");
        sink.append(">>> Pushing image (" + ctx.buildLocation() + ") " + image);
        runBuild(ctx, sink, "docker push " + image, null);
    }
}
