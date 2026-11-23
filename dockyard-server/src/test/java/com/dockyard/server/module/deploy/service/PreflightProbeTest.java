package com.dockyard.server.module.deploy.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * Preflight-probe tests: shape and safety boundaries of the writability and stale-artifact clauses
 * <p>
 * Clauses use single-quoted paths, stay on one line, and never carry double quotes (double-quoted command
 * substitution mis-parses when args pass through ProcessBuilder on Git Bash); the fallback order is locked
 * by {@code writabilityCheck_probesEveryLevelInOrder}
 */
class PreflightProbeTest {

    @Test
    void ancestorChain_listsSelfThenParentsUpToRoot() {
        assertEquals(List.of("/home/ubuntu/workspace/gim", "/home/ubuntu/workspace",
                        "/home/ubuntu", "/home", "/"),
                PreflightProbe.ancestorChain("/home/ubuntu/workspace/gim"));
    }

    @Test
    void ancestorChain_normalizesTrailingSlashAndRoot() {
        assertEquals(List.of("/home/dockyard", "/home", "/"),
                PreflightProbe.ancestorChain("/home/dockyard/"));
        assertEquals(List.of("/"), PreflightProbe.ancestorChain("/"));
    }

    @Test
    void ancestorChain_rejectsNonPosixAndUnsafePaths() {
        // Windows drive-letter paths: POSIX test -w cannot judge ACLs; better to under-report
        assertTrue(PreflightProbe.ancestorChain("D:\\build\\ws").isEmpty());
        assertTrue(PreflightProbe.ancestorChain("D:/build/ws").isEmpty());
        assertTrue(PreflightProbe.ancestorChain("relative/ws").isEmpty());
        // A single quote can close the command, must be rejected
        assertTrue(PreflightProbe.ancestorChain("/home/a'; rm -rf /").isEmpty());
        assertTrue(PreflightProbe.ancestorChain(null).isEmpty());
    }

    @Test
    void writabilityCheck_probesEveryLevelInOrder() {
        String clause = PreflightProbe.writabilityCheck("ws:dy:0", "/home/dockyard");
        assertEquals("echo ws:dy:0=$( ( test -d '/home/dockyard' && test -w '/home/dockyard' && echo writable )"
                        + " || ( test -d '/home' && test -w '/home' && echo creatable )"
                        + " || ( test -d '/' && test -w '/' && echo creatable ) || echo denied )",
                clause);
    }

    @Test
    void writabilityCheck_keepsCommandQuotableAndSingleLine() {
        String clause = PreflightProbe.writabilityCheck("dir:dy-web", "/home/deploy app/deploy");
        assertFalse(clause.contains("\""), clause);
        assertFalse(clause.contains("\n"), clause);
        assertTrue(clause.startsWith("echo dir:dy-web=$("), clause);
        // A dir with spaces must be quoted as a whole, otherwise test -d's argument splits
        assertTrue(clause.contains("test -d '/home/deploy app'"), clause);
    }

    @Test
    void writabilityCheck_returnsNullForUnprobeableInput() {
        assertNull(PreflightProbe.writabilityCheck("ws:gim", "D:\\ws"));
        assertNull(PreflightProbe.writabilityCheck("ws:gim; rm", "/home/gim"), "a key with illegal chars must not be spliced into the command");
        assertNull(PreflightProbe.writabilityCheck(null, "/home/gim"));
    }

    @Test
    void writabilityCheck_boundsDepthForDeepPath() {
        String clause = PreflightProbe.writabilityCheck("ws:deep", "/a" + "/b".repeat(20));
        assertNotNull(clause);
        // Over-deep chains truncate at the cap, keeping command length in check
        assertEquals(8, clause.split("test -d").length - 1, clause);
    }

    @Test
    void isProbeable_alignsWithAncestorChain() {
        // The two bars must align: with a mismatch an unprobeable path yields an item that can never resolve,
        // preflight shows "not probed" and mislabels it as passed (this is exactly how a D:// path configured
        // on a Linux build machine slipped through)
        for (String path : List.of("/home/dockyard", "/data/build/dockyard/", "/", "D:/build/ws",
                "D:\\build\\ws", "relative/ws", "/home/a'; rm -rf /", " ")) {
            assertEquals(!PreflightProbe.ancestorChain(path).isEmpty(), PreflightProbe.isProbeable(path), path);
        }
        assertFalse(PreflightProbe.isProbeable(null));
        assertTrue(PreflightProbe.isProbeable("/home/dockyard"));
        assertFalse(PreflightProbe.isProbeable("D:/build/ws"), "drive-letter paths are unjudgeable on POSIX and must not count as probeable");
    }

    @Test
    void classify_flagsWindowsPathOnlyOnPosixHost() {
        assertEquals(PreflightProbe.PathShape.PROBEABLE, PreflightProbe.classify("/home/dockyard", "Linux"));
        // A drive-letter path on a Linux build machine: mkdir is bound to fail, report it as an error
        assertEquals(PreflightProbe.PathShape.WINDOWS_ON_POSIX, PreflightProbe.classify("D://home/dockyard", "Linux"));
        assertEquals(PreflightProbe.PathShape.WINDOWS_ON_POSIX, PreflightProbe.classify("D:\\build\\ws", "Darwin"));
        // On a Windows build machine (Git Bash) drive-letter paths are normal config and ACLs are unjudgeable: no verdict
        assertEquals(PreflightProbe.PathShape.WINDOWS_UNCHECKED,
                PreflightProbe.classify("D:/build/ws", "MINGW64_NT-10.0-19045"));
        assertEquals(PreflightProbe.PathShape.WINDOWS_UNCHECKED, PreflightProbe.classify("D:/build/ws", ""));
        assertEquals(PreflightProbe.PathShape.WINDOWS_UNCHECKED, PreflightProbe.classify("D:/build/ws", null));
        // Relative paths and illegal chars are unusable as a workspace on any machine
        assertEquals(PreflightProbe.PathShape.ILLEGAL, PreflightProbe.classify("build/ws", "Linux"));
        assertEquals(PreflightProbe.PathShape.ILLEGAL, PreflightProbe.classify("/home/a'; rm -rf /", "Linux"));
    }

    @Test
    void isPosixOs_acceptsOnlyLinuxAndDarwin() {
        assertTrue(PreflightProbe.isPosixOs("Linux"));
        assertTrue(PreflightProbe.isPosixOs("Darwin"));
        assertFalse(PreflightProbe.isPosixOs("MINGW64_NT-10.0-19045"));
        assertFalse(PreflightProbe.isPosixOs("CYGWIN"));
        assertFalse(PreflightProbe.isPosixOs("unknown"));
        assertFalse(PreflightProbe.isPosixOs(""));
        assertFalse(PreflightProbe.isPosixOs(null));
    }

    @Test
    void staleArtifactCheck_locksClauseShape() {
        // This clause was verified in a real container run: a root-owned 755 target matches for a normal user; when everything is writable the output is empty
        assertEquals("echo art:dy:0=$( ( test -d '/home/dockyard'"
                        + " && find '/home/dockyard' -maxdepth 3 -type d -name target ! -writable -print"
                        + " 2>/dev/null | head -1 ) )",
                PreflightProbe.staleArtifactCheck("art:dy:0", "/home/dockyard"));
    }

    @Test
    void staleArtifactCheck_usesWritableTestNotPermBits() {
        // Must be -writable (judged by the actual run user), not -perm -u+w: a root-owned target still carries
        // u+w, and judging by permission bits misses exactly the case this item reports (verified in a container:
        // with mod1/target as root:root 755, -perm does not match)
        String clause = PreflightProbe.staleArtifactCheck("art:dy:0", "/home/dockyard");
        assertTrue(clause.contains("! -writable"), clause);
        assertFalse(clause.contains("-perm"), clause);
    }

    @Test
    void staleArtifactCheck_normalizesTrailingSlashAndKeepsQuotable() {
        String clause = PreflightProbe.staleArtifactCheck("art:dy-web:1", "/home/deploy app/gim/");
        assertNotNull(clause);
        assertFalse(clause.contains("\""), clause);
        assertFalse(clause.contains("\n"), clause);
        // Trailing slashes normalized; paths with spaces quoted as a whole, otherwise find's start dir splits
        assertTrue(clause.contains("test -d '/home/deploy app/gim'"), clause);
        assertTrue(clause.contains("find '/home/deploy app/gim'"), clause);
    }

    @Test
    void staleArtifactCheck_returnsNullForUnprobeableInput() {
        // Same bar as the writability probe: unprobeable paths must not yield an item that can never resolve
        assertNull(PreflightProbe.staleArtifactCheck("art:gim", "D:\\ws"));
        assertNull(PreflightProbe.staleArtifactCheck("art:gim", "relative/ws"));
        assertNull(PreflightProbe.staleArtifactCheck("art:gim", " "));
        assertNull(PreflightProbe.staleArtifactCheck("art:gim; rm -rf /", "/home/gim"),
                "a key with illegal chars must not be spliced into the command");
        assertNull(PreflightProbe.staleArtifactCheck(null, "/home/gim"));
    }
}
