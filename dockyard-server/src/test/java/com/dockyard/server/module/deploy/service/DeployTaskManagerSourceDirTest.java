package com.dockyard.server.module.deploy.service;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Preflight "build-dir vs checkout-dir consistency" verdict tests: pure logic only, no probe session involved
 */
class DeployTaskManagerSourceDirTest {

    @Test
    void buildDirOutsideCheckoutDirsShouldBeReported() {
        String message = DeployTaskManager.sourceDirMismatch(
                Set.of("/home/ubuntu/dockyard"), List.of("/data/build/gateway"));

        assertNotNull(message);
        assertTrue(message.contains("/data/build/gateway"), message);
        assertTrue(message.contains("/home/ubuntu/dockyard"), message);
        assertTrue(message.contains("configure both sides to use the same workspace directory"), message);
    }

    /** Multi-repo orchestration: a build dir matching any checkout dir counts as consistent; trailing-slash differences are not differences */
    @Test
    void buildDirMatchingAnyCheckoutDirShouldStaySilent() {
        assertNull(DeployTaskManager.sourceDirMismatch(
                Set.of("/ws/a", "/ws/b"), List.of("/ws/a/")));
    }

    /** No verdict when either side is missing (no checkout step — image delivered externally, or the build dir carries ${} placeholders leaving the probe set empty) */
    @Test
    void missingEitherSideShouldStaySilent() {
        assertNull(DeployTaskManager.sourceDirMismatch(Set.of(), List.of("/ws/a")));
        assertNull(DeployTaskManager.sourceDirMismatch(Set.of("/ws/a"), List.of()));
    }

    /** Dirs in the hint are normalized: no two spellings caused by trailing slashes */
    @Test
    void mismatchMessageShouldQuoteNormalizedDirs() {
        String message = DeployTaskManager.sourceDirMismatch(Set.of("/ws/src/"), List.of("/ws/out/"));

        assertNotNull(message);
        assertTrue(message.startsWith("Build dir(s) /ws/out is not the workspace of any source-checkout step (/ws/src)"), message);
    }

    @Test
    void normalizeDirShouldStripTrailingSeparatorsOnly() {
        assertEquals("/ws", DeployTaskManager.normalizeDir("/ws/"));
        assertEquals("/ws", DeployTaskManager.normalizeDir(" /ws// "));
        assertEquals("D:/ws", DeployTaskManager.normalizeDir("D:/ws/"));
        // Stripping separators leaves the root empty, so the original value is kept
        assertEquals("/", DeployTaskManager.normalizeDir("/"));
    }
}
