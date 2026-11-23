package com.dockyard.server.module.deploy.flow;

import com.dockyard.server.module.deploy.engine.LogStreamService;
import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.module.deploy.repository.DeployTaskStepRepository;
import com.dockyard.server.module.deploy.step.StepContext;
import com.dockyard.server.module.deploy.step.StepExecutor;
import com.dockyard.server.ssh.RecordingCommandRunner;
import com.dockyard.server.domain.entity.DeployService;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployTask;
import com.dockyard.server.domain.entity.DeployTaskStep;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pipeline executor tests: sequential execution, failure skipping, step records and SSE events
 */
class PipelineFlowTest {

    private DeployTaskStepRepository stepRepository;
    private LogStreamService logStreamService;
    private TaskLogSink sink;
    private StepExecutor okExecutor;
    private StepExecutor badExecutor;
    private PipelineFlow flow;

    @BeforeEach
    void setUp() {
        stepRepository = mock(DeployTaskStepRepository.class);
        logStreamService = mock(LogStreamService.class);
        okExecutor = mock(StepExecutor.class);
        when(okExecutor.type()).thenReturn("ok");
        badExecutor = mock(StepExecutor.class);
        when(badExecutor.type()).thenReturn("bad");
        try {
            doThrow(new IllegalStateException("boom")).when(badExecutor)
                    .execute(any(), any(), any());
        } catch (Exception ignored) {
            // stub declares no checked exception
        }
        flow = new PipelineFlow(stepRepository, logStreamService, List.of(okExecutor, badExecutor));
        sink = new TaskLogSink(1L, mock(DeployTaskLogRepository.class), logStreamService);
    }

    private StepContext buildContext() {
        DeployServer server = new DeployServer();
        server.setId(1L);
        DeployService service = new DeployService();
        service.setId(10L);
        service.setName("dockyard-server");
        DeployTask task = new DeployTask();
        task.setId(100L);
        task.setDeployTag("v1.2.0");
        return new StepContext(new RecordingCommandRunner(), null, server, service, task, "v1.2.0", null);
    }

    private PipelineStepDef def(String type, String name) {
        PipelineStepDef d = new PipelineStepDef();
        d.setType(type);
        d.setName(name);
        d.setConfig(Map.of());
        return d;
    }

    @Test
    void shouldExecuteAllStepsInOrder() throws Exception {
        flow.run(buildContext(), List.of(def("ok", "step-1"), def("ok", "step-2")), sink);

        // Two step records
        ArgumentCaptor<DeployTaskStep> captor = ArgumentCaptor.forClass(DeployTaskStep.class);
        verify(stepRepository, times(2)).insert(captor.capture());
        List<DeployTaskStep> records = captor.getAllValues();
        assertEquals(1, records.get(0).getStepNo());
        assertEquals("step-1", records.get(0).getName());
        assertEquals(2, records.get(1).getStepNo());
        // All persisted as success (updateById wraps up right after insert)
        verify(stepRepository, times(2)).updateById(any(DeployTaskStep.class));
        // One step event per begin/end
        verify(logStreamService, times(4)).sendStep(any(), any());
    }

    @Test
    void shouldRecordLogLineRange() throws Exception {
        flow.run(buildContext(), List.of(def("ok", "step-1")), sink);

        ArgumentCaptor<DeployTaskStep> insertCaptor = ArgumentCaptor.forClass(DeployTaskStep.class);
        verify(stepRepository).insert(insertCaptor.capture());
        // Log-range line numbers recorded (the step-header log line, current max line number + 1)
        assertEquals(Integer.valueOf(1), insertCaptor.getValue().getLogStartLine());

        ArgumentCaptor<DeployTaskStep> updateCaptor = ArgumentCaptor.forClass(DeployTaskStep.class);
        verify(stepRepository).updateById(updateCaptor.capture());
        assertEquals("success", updateCaptor.getValue().getStatus());
        assertEquals(Integer.valueOf(1), updateCaptor.getValue().getLogEndLine());
    }

    @Test
    void failureShouldSkipRemainingStepsAndRethrow() {
        List<PipelineStepDef> steps = List.of(
                def("ok", "step-1"), def("bad", "step-2"), def("ok", "step-3"));

        assertThrows(IllegalStateException.class, () -> flow.run(buildContext(), steps, sink));

        // Three inserts: two in-flight records plus one skipped.
        // Note: the first two records share the reference updated by updateById, whose status was already
        // finalized, so the assertions check final states
        ArgumentCaptor<DeployTaskStep> captor = ArgumentCaptor.forClass(DeployTaskStep.class);
        verify(stepRepository, times(3)).insert(captor.capture());
        List<DeployTaskStep> records = captor.getAllValues();
        assertEquals("success", records.get(0).getStatus());
        assertEquals("failed", records.get(1).getStatus());
        assertEquals("skipped", records.get(2).getStatus());
        assertEquals(3, records.get(2).getStepNo());
        assertEquals("step-3", records.get(2).getName());

        // Two updateById calls: success + failed (skipped gets no wrap-up)
        ArgumentCaptor<DeployTaskStep> updateCaptor = ArgumentCaptor.forClass(DeployTaskStep.class);
        verify(stepRepository, times(2)).updateById(updateCaptor.capture());
        assertEquals("success", updateCaptor.getAllValues().get(0).getStatus());
        assertEquals("failed", updateCaptor.getAllValues().get(1).getStatus());
    }

    @Test
    void unknownStepTypeShouldFailTask() {
        assertThrows(IllegalArgumentException.class,
                () -> flow.run(buildContext(), List.of(def("no_such_type", "unknown step")), sink));
    }
}
