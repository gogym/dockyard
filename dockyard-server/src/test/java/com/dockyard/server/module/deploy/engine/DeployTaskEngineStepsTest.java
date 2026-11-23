package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.module.deploy.flow.PipelineFlow;
import com.dockyard.server.module.deploy.repository.DeployLeaseRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskStepRepository;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;

/**
 * Compat synthesis tests: without pipelineSteps, default steps equivalent to the legacy deployType are
 * synthesized (zero migration for existing services)
 */
class DeployTaskEngineStepsTest {

    private final DeployTaskEngine engine = new DeployTaskEngine(
            mock(DeployTaskRepository.class),
            mock(DeployTaskLogRepository.class),
            mock(DeployServiceRepository.class),
            mock(DeployServerManager.class),
            mock(SshExecutor.class),
            mock(LogStreamService.class),
            mock(PipelineFlow.class),
            mock(DeployTaskStepRepository.class),
            mock(DeployLeaseRepository.class),
            new JenkinsProperties(),
            mock(NotifyService.class),
            mock(ApplicationEventPublisher.class));

    private DeployService buildService(String deployType) {
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        service.setDeployType(deployType);
        service.setDeployDir("/home/dockyard");
        service.setHealthTimeoutSeconds(60);
        service.setHealthIntervalSeconds(5);
        return service;
    }

    @Test
    void dockerComposeWithoutHealthUrlShouldSynthesizeSingleStep() {
        List<PipelineStepDef> steps = engine.synthDefaultSteps(buildService("docker_compose"));

        assertEquals(1, steps.size());
        PipelineStepDef compose = steps.get(0);
        assertEquals("compose_deploy", compose.getType());
        assertEquals("/home/dockyard", compose.getConfig().get("deployDir"));
    }

    @Test
    void dockerComposeWithHealthUrlShouldAppendHealthCheckStep() {
        DeployService service = buildService("docker_compose");
        service.setHealthCheckUrl("http://localhost:6688/actuator/health");

        List<PipelineStepDef> steps = engine.synthDefaultSteps(service);

        assertEquals(2, steps.size());
        PipelineStepDef health = steps.get(1);
        assertEquals("health_check", health.getType());
        assertEquals("http://localhost:6688/actuator/health", health.getConfig().get("url"));
        assertEquals(60, health.getConfig().get("timeoutSeconds"));
        assertEquals(5, health.getConfig().get("intervalSeconds"));
    }

    @Test
    void customScriptShouldSynthesizeScriptStep() {
        DeployService service = buildService("custom_script");
        service.setScriptCommands("[\"echo hello\",\"cd /opt && ls\"]");

        List<PipelineStepDef> steps = engine.synthDefaultSteps(service);

        assertEquals(1, steps.size());
        PipelineStepDef script = steps.get(0);
        assertEquals("script", script.getType());
        assertEquals(List.of("echo hello", "cd /opt && ls"), script.getConfig().get("commands"));
    }

    @Test
    void customScriptWithHealthUrlShouldAppendHealthCheckStep() {
        DeployService service = buildService("custom_script");
        service.setScriptCommands("[\"echo hello\"]");
        service.setHealthCheckUrl("http://localhost:6688/actuator/health");

        List<PipelineStepDef> steps = engine.synthDefaultSteps(service);

        assertEquals(2, steps.size());
        assertEquals("script", steps.get(0).getType());
        assertEquals("health_check", steps.get(1).getType());
    }

    @Test
    void configuredPipelineStepsShouldTakePriority() throws Exception {
        DeployService service = buildService("docker_compose");
        service.setPipelineSteps(
                "[{\"type\":\"script\",\"name\":\"custom\",\"config\":{\"commands\":[\"echo hi\"]}}]");

        List<PipelineStepDef> steps = engine.resolveSteps(service);

        assertEquals(1, steps.size());
        assertEquals("script", steps.get(0).getType());
        assertEquals("custom", steps.get(0).getName());
        assertTrue(steps.get(0).getConfig().containsKey("commands"));
    }
}
