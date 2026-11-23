package com.dockyard.server.module.deploy.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Preflight "undeletable stale build artifacts" message tests: pure wording only, no probe session involved
 * <p>
 * Locks three things: the exact directory (locates which module's artifact), the why (shared workspace plus
 * container-mode-build ownership side effects), and the fix (a copy-paste-runnable clean command plus the
 * long-term convergence direction)
 */
class DeployTaskManagerArtifactTest {

    @Test
    void message_shouldGivePathCauseAndRunnableFix() {
        String path = "/home/ubuntu/dockyard/dockyard-common/target";

        String message = DeployTaskManager.staleArtifactMessage(path, "");

        assertTrue(message.contains(path), message);
        assertTrue(message.contains("built in container mode"), message);
        assertTrue(message.contains("sudo rm -rf '" + path + "'"), message);
        assertTrue(message.contains("host toolchain build"), message);
        assertFalse(message.contains("(build machine "), message);
    }

    /** When the workspace is on a build machine other than the main session, the location must be stated, otherwise users clean the wrong machine */
    @Test
    void message_shouldCarryLocationSuffix() {
        String message = DeployTaskManager.staleArtifactMessage("/data/ws/api/target", "build machine builder (ubuntu@10.0.0.9:22)");

        assertTrue(message.contains("/data/ws/api/target (build machine builder (ubuntu@10.0.0.9:22))"), message);
    }

    /** The probe value is find's raw output path, echoed as-is with no normalization (double slashes copied too, for direct paste-and-run) */
    @Test
    void message_shouldNotRewritePath() {
        String message = DeployTaskManager.staleArtifactMessage("/data//ws/target", "");

        assertTrue(message.contains("Undeletable stale build artifacts: /data//ws/target"), message);
    }
}
