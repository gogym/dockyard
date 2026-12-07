package com.dockyard.server.module.deploy.step;

import org.junit.jupiter.api.Test;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Command failure message tests: permission-type and stale-artifact output recognition, line/length caps,
 * actionable hint shape
 */
class CommandFailureTest {

    /**
     * Real-world error line: the whole line far exceeds the single-line cap, and "Failed to delete" lands
     * after 160 chars, locking down the "truncation must not cut off the path" behavior
     */
    private static final String MVN_CLEAN_FAIL = "[ERROR] Failed to execute goal "
            + "org.apache.maven.plugins:maven-clean-plugin:3.5.0:clean (default-clean) on project "
            + "dockyard-common: Failed to clean project: Failed to delete /home/ubuntu/dockyard/"
            + "dockyard-common/target/maven-status/maven-compiler-plugin/testCompile/"
            + "default-testCompile/inputFiles.lst -> [Help 1]";

    private Queue<String> hits = new ConcurrentLinkedQueue<>();

    @Test
    void collect_ignoresOrdinaryOutput() {
        CommandFailure.collect(hits, "npm ERR! code 1");
        CommandFailure.collect(hits, "fatal: repository not found");
        CommandFailure.collect(hits, null);
        CommandFailure.collect(hits, "");

        assertTrue(hits.isEmpty(), "ordinary failure output must not be treated as a permission problem: " + hits);
        assertEquals("Command execution failed (exit code 1)", CommandFailure.message(1, hits, "build machine x"),
                "keeps the plain copy without permission clues, no unrelated hints");
    }

    @Test
    void collect_detectsChineseLocaleDenied() {
        String line = "mkdir: 无法创建目录 \"/home/dockyard\": 权限不够";
        CommandFailure.collect(hits, line);

        String message = CommandFailure.message(1, hits, "build machine test-server (ubuntu@10.126.126.1:22)");
        assertEquals("Command execution failed (exit code 1), likely insufficient permissions"
                        + ", execution location: build machine test-server (ubuntu@10.126.126.1:22)"
                        + ": " + line + "; switch to a directory writable by the run user, or pre-create the directory on that machine and grant it to the run user",
                message);
    }

    @Test
    void collect_detectsEnglishAndWindowsWording() {
        CommandFailure.collect(hits, "touch: cannot touch '/a/b': Permission denied");
        CommandFailure.collect(hits, "sh: /usr/bin/docker: Operation not permitted");
        CommandFailure.collect(hits, "系统找不到指定的路径。Access is denied.");
        CommandFailure.collect(hits, "mkdir /data: Read-only file system");
        CommandFailure.collect(hits, "npm ERR! EACCES: permission denied, mkdir '/usr/lib/node_modules'");

        // Cap of 3 lines, keeping the earliest errors
        assertEquals(3, hits.size(), hits.toString());
        assertTrue(hits.contains("touch: cannot touch '/a/b': Permission denied"), hits.toString());
        String message = CommandFailure.message(1, hits, null);
        assertFalse(message.contains("execution location"), message);
        assertTrue(message.startsWith("Command execution failed (exit code 1), likely insufficient permissions: "), message);
    }

    @Test
    void collect_truncatesLongLine() {
        CommandFailure.collect(hits, "Permission denied: " + "x".repeat(300));

        String hit = hits.poll();
        assertTrue(hit.endsWith("..."), hit);
        // Whole line truncated to the cap then the ellipsis, regardless of prefix length
        assertEquals(160 + 3, hit.length(), hit);
    }

    @Test
    void message_joinsMultipleLines() {
        CommandFailure.collect(hits, "Permission denied (publickey)");
        CommandFailure.collect(hits, "mkdir: 权限不够");

        String message = CommandFailure.message(127, hits, "target server web (root@1.2.3.4:22)");
        assertTrue(message.contains("Permission denied (publickey) / mkdir: 权限不够"), message);
        assertTrue(message.contains("exit code 127"), message);
    }

    @Test
    void collect_detectsMavenCleanFailureWithoutPermissionWord() {
        // Maven gives no delete-failure reason (File.delete() silently returns false on POSIX), the line carries no permission wording
        CommandFailure.collect(hits, MVN_CLEAN_FAIL);

        assertEquals(1, hits.size(), hits.toString());
        String hit = hits.peek();
        assertFalse(hit.endsWith("..."), "the path must not be truncated from the line start: " + hit);
        assertTrue(hit.startsWith("Failed to delete "), hit);

        String message = CommandFailure.message(1, hits, "build machine prod (ubuntu@10.0.0.1:22)");
        assertTrue(message.contains("likely stale build artifacts in the workspace that cannot be deleted"), message);
        assertFalse(message.contains("likely insufficient permissions"), message);
        // Completely different fix: not changing the directory but removing the specific artifact as root
        assertTrue(message.contains("sudo rm -rf '/home/ubuntu/dockyard/dockyard-common/target/maven-status"
                + "/maven-compiler-plugin/testCompile/default-testCompile/inputFiles.lst'"), message);
        assertTrue(message.contains("built with container mode"), message);
    }

    @Test
    void collect_staleArtifactWithoutPathFallsBackToGenericHint() {
        CommandFailure.collect(hits, "Failed to clean project: Failed to delete");

        String message = CommandFailure.message(1, hits, null);
        assertTrue(message.contains("delete those artifact directories as root on that machine and retry"), message);
        assertFalse(message.contains("sudo rm -rf '"), message);
    }

    @Test
    void collect_ignoresOtherBuildFailures() {
        // Build errors other than delete failures must not enter this branch, otherwise every compile error would misleadingly be reported as "stale artifacts"
        CommandFailure.collect(hits, "[INFO] BUILD FAILURE");
        CommandFailure.collect(hits, "[ERROR] /src/Main.java:[3,10] cannot find symbol");
        CommandFailure.collect(hits, "[ERROR] Failed to execute goal maven-compiler-plugin:3.13.0:compile "
                + "on project dockyard: compilation failure");

        assertTrue(hits.isEmpty(), hits.toString());
    }

    @Test
    void collect_detectsDubiousOwnershipAndQuotesBothFixes() {
        String line = "fatal: detected dubious ownership in repository at '/home/gim-pro'";
        CommandFailure.collect(hits, line);
        // One checkout chain runs "(git remote add || git remote set-url)", so git prints the identical fatal
        // twice; the duplicate must not be echoed back into errorMsg
        CommandFailure.collect(hits, line);

        assertEquals(1, hits.size(), hits.toString());

        String message = CommandFailure.message(128, hits, "build machine gim (gimpro@10.0.0.9:22)");
        assertTrue(message.contains("exit code 128"), message);
        assertTrue(message.contains("likely the git repository is owned by a different user"), message);
        assertFalse(message.contains("likely insufficient permissions"), message);
        // Both fix options carry the real path, and the account is named from the execution location
        assertTrue(message.contains("ls -ld '/home/gim-pro'"), message);
        assertTrue(message.contains("git runs as 'gimpro'"), message);
        assertTrue(message.contains("git config --global --add safe.directory '/home/gim-pro'"), message);
        assertTrue(message.contains("sudo chown -R 'gimpro' '/home/gim-pro'"), message);
        // The most common follow-up bug: setting the exemption under the wrong account
        assertTrue(message.contains("safe.directory is per-user"), message);
    }

    @Test
    void dubiousOwnership_withoutSshUserKeepsPlaceholder() {
        CommandFailure.collect(hits, "fatal: detected dubious ownership in repository at '/home/gim-pro'");

        // "platform host" names no account, so chown keeps a placeholder instead of guessing one
        String message = CommandFailure.message(128, hits, "platform host");
        assertTrue(message.contains("sudo chown -R <run user> '/home/gim-pro'"), message);
        assertTrue(message.contains("either exempt the directory as the user running git"), message);
        assertFalse(message.contains("git runs as '"), message);
    }

    @Test
    void collect_ignoresOrdinaryGitFailures() {
        // Other git fatals must not be misreported as an ownership mismatch
        CommandFailure.collect(hits, "fatal: repository 'https://example.com/x.git/' not found");
        CommandFailure.collect(hits, "fatal: unable to access: Failed to connect to github.com port 443");

        assertTrue(hits.isEmpty(), hits.toString());
        assertEquals("Command execution failed (exit code 128)", CommandFailure.message(128, hits, "platform host"));
    }
}
