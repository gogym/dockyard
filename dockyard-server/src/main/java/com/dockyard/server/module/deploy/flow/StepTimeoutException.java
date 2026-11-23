package com.dockyard.server.module.deploy.flow;

/**
 * Step-level execution timeout (fired when the step's timeoutSeconds elapses)
 * <p>
 * Distinguished from manual cancellation ({@link InterruptedException}): timeouts fail and
 * participate in retry, manual cancellation does not retry
 */
public class StepTimeoutException extends RuntimeException {

    private static final long serialVersionUID = 1L;

    public StepTimeoutException(String message) {
        super(message);
    }
}
