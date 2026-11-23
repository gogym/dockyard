package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.HealthChecker;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.springframework.stereotype.Component;

/**
 * Health check step: polls curl on the target server; timeout/interval can be overridden
 * per step, taking precedence over service-level defaults
 */
@Component
public class HealthCheckStep extends AbstractStepExecutor {

    private final HealthChecker healthChecker;

    public HealthCheckStep(CredentialCipher cipher, HealthChecker healthChecker) {
        super(cipher);
        this.healthChecker = healthChecker;
    }

    @Override
    public String type() {
        return "health_check";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String url = StepVariableResolver.resolve(config.strOrNull("url"), ctx);
        Integer timeout = config.intVal("timeoutSeconds", null);
        Integer interval = config.intVal("intervalSeconds", null);
        if (timeout == null) {
            timeout = ctx.service().getHealthTimeoutSeconds() == null ? 300 : ctx.service().getHealthTimeoutSeconds();
        }
        if (interval == null) {
            interval = ctx.service().getHealthIntervalSeconds() == null ? 10 : ctx.service().getHealthIntervalSeconds();
        }
        healthChecker.waitHealthy(ctx.remoteRunner(), url, timeout, interval, sink);
    }
}
