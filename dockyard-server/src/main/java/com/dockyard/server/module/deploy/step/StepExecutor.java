package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.domain.dto.req.PipelineStepDef;

/**
 * Pipeline step executor
 */
public interface StepExecutor {

    /**
     * Step type supported by this executor (corresponds to PipelineStepDef.TYPES)
     */
    String type();

    /**
     * Execute the step (command output is streamed through sink in real time; a failure
     * throws and aborts the whole task)
     */
    void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception;
}
