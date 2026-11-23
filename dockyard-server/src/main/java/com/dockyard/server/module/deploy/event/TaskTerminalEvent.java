package com.dockyard.server.module.deploy.event;

/**
 * Deploy task terminal-state event (success/failed/canceled, including watchdog termination
 * and manual cancellation)
 * <p>
 * Published by {@code DeployTaskEngine} after the task reaches a terminal state; subscribers
 * (e.g. the orchestration group driver) handle it event-driven instead of high-frequency
 * polling. Synchronous event: subscribers must catch exceptions themselves so the engine
 * main flow is unaffected.
 */
public record TaskTerminalEvent(Long taskId, String status) {
}
