package com.dockyard.server.module.deploy.flow;

/**
 * Manual confirmation gate signal: thrown by {@link PipelineFlow} when a manualConfirm step
 * is reached and not yet released; the engine catches it, sets the task to awaiting_approval
 * and records the pending step number. After approval the task re-enqueues with this
 * exception's step as the resume breakpoint (the step is then auto-released)
 */
public class StepGateException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    /** Step number waiting for confirmation */
    private final int stepNo;

    public StepGateException(int stepNo) {
        super("Step " + stepNo + " is waiting for manual confirmation");
        this.stepNo = stepNo;
    }

    public int getStepNo() {
        return stepNo;
    }
}
