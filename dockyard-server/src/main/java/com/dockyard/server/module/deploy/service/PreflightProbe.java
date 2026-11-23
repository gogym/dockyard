package com.dockyard.server.module.deploy.service;

import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.LocalShell;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Deploy-preflight probe for directory write permission: read-only command construction and verdict
 * value conventions.
 * <p>
 * Preflight used to check only whether the dir exists; when "the dir sits under a non-writable parent"
 * (e.g. a normal user creating a workspace under /home), preflight passed green yet the real deploy
 * failed. This class asks "can it be written" directly so preflight can give actionable hints.
 * <p>
 * Probe commands must stay read-only (creating nothing) and must contain no double quotes — when
 * Git Bash (MSYS bash.exe) receives args from Java ProcessBuilder, $(...) embedded inside double
 * quotes gets mis-parsed, so paths are always wrapped in single quotes
 */
public final class PreflightProbe {

    /** The dir exists and is writable by the executing user */
    public static final String WRITABLE = "writable";

    /** The dir does not exist, but some ancestor is writable — it can be auto-created at deploy time */
    public static final String CREATABLE = "creatable";

    /** The dir does not exist and no ancestor is writable — the executing user cannot create it */
    public static final String DENIED = "denied";

    /** Ancestor-chain depth cap: normal deploy paths are far shallower; the cap only bounds command length */
    private static final int MAX_ANCESTORS = 8;

    /**
     * Artifact scan depth: {@code <workspace>/<module>/target} is 2 levels, one more level covers module
     * grouping (scanning deeper would false-positive source dirs that happen to be named target)
     */
    private static final int MAX_ARTIFACT_DEPTH = 3;

    /** uname -s prefixes meaning POSIX semantics; Windows reports MINGW64_NT/CYGWIN/MSYS, or has no uname at all */
    private static final Set<String> POSIX_OS_PREFIXES = Set.of("Linux", "Darwin");

    /**
     * Shape classification of a path on the target executing machine (preflight decides whether to probe
     * or to conclude directly)
     */
    public enum PathShape {
        /** A valid POSIX absolute path: writability probing can run */
        PROBEABLE,
        /** A Windows drive-letter path on a POSIX shell: the path cannot exist there, a config error */
        WINDOWS_ON_POSIX,
        /** A Windows drive-letter path with the executor's shell unknown or also Windows: POSIX commands cannot judge NTFS ACLs, no verdict */
        WINDOWS_UNCHECKED,
        /** Relative path, backslashes, or illegal chars: unusable as an absolute path on any machine */
        ILLEGAL
    }

    private PreflightProbe() {
    }

    /**
     * The path itself plus each ancestor (root included), deduped and ordered shallow-last.
     * <p>
     * Non-POSIX absolute paths (Windows drive letters, relative paths, backslashes) and paths with illegal
     * chars return an empty list, meaning "do not probe": POSIX test -w cannot judge Windows ACLs — prefer
     * under-reporting over a wrong failure
     */
    public static List<String> ancestorChain(String path) {
        if (path == null) {
            return List.of();
        }
        String normalized = path.trim();
        if (!normalized.startsWith("/") || normalized.indexOf('\\') >= 0) {
            return List.of();
        }
        while (normalized.length() > 1 && normalized.endsWith("/")) {
            normalized = normalized.substring(0, normalized.length() - 1);
        }
        Set<String> chain = new LinkedHashSet<>();
        if (!isProbeable(normalized)) {
            return List.of();
        }
        chain.add(normalized);
        String current = normalized;
        while (chain.size() < MAX_ANCESTORS) {
            int idx = current.lastIndexOf('/');
            if (idx <= 0) {
                break;
            }
            current = current.substring(0, idx);
            if (!isProbeable(current)) {
                break;
            }
            chain.add(current.isEmpty() ? "/" : current);
        }
        if (chain.size() < MAX_ANCESTORS) {
            chain.add("/");
        }
        return new ArrayList<>(chain);
    }

    /**
     * Builds a {@code echo <key>=<verdict>} probe clause; verdict values are the class constants.
     * <p>
     * Each test/echo group must be parenthesized: in shell, {@code &&} and {@code ||} are **equal
     * precedence, left-associative**; the flat form {@code a && b && echo x || c && echo y} still runs
     * {@code && c} once the first half succeeds, so one key would emit two values (verified in a container:
     * A=writable denied)
     *
     * @return null when the path or key is unsuitable for the command (the caller skips that probe)
     */
    public static String writabilityCheck(String key, String path) {
        if (key == null || !key.matches("^[A-Za-z0-9._:-]+$")) {
            return null;
        }
        List<String> chain = ancestorChain(path);
        if (chain.isEmpty()) {
            return null;
        }
        StringBuilder cmd = new StringBuilder("echo ").append(key).append("=$(");
        for (int i = 0; i < chain.size(); i++) {
            String dir = chain.get(i);
            cmd.append(i == 0 ? " ( " : " || ( ")
                    .append("test -d '").append(dir).append("'")
                    .append(" && test -w '").append(dir).append("'")
                    .append(" && echo ").append(i == 0 ? WRITABLE : CREATABLE)
                    .append(" )");
        }
        return cmd.append(" || echo ").append(DENIED).append(" )").toString();
    }

    /**
     * Builds a probe clause for "stale build artifacts the workspace cannot delete": prints the first
     * path found, or an empty string when none.
     * <p>
     * A writable workspace says nothing about artifacts inside: when Maven/Gradle's clean cannot delete a
     * target owned by someone else it merely logs "Failed to delete" (POSIX {@code File.delete()} silently
     * returns false with no reason), so a workspace-permission-only preflight stays green while the build
     * still fails. This asks for that specific artifact dir directly.
     * <p>
     * When {@code -writable} is unsupported (e.g. BusyBox find), the error goes to stderr and is dropped;
     * an empty output means "no issue found": prefer under-reporting over a false failure
     *
     * @return the probe clause; null when the path is unprobeable or the key is invalid (the caller skips it)
     */
    public static String staleArtifactCheck(String key, String path) {
        if (key == null || !key.matches("^[A-Za-z0-9._:-]+$") || !isProbeable(path)) {
            return null;
        }
        String dir = path.trim().replaceAll("/+$", "");
        if (dir.isEmpty()) {
            dir = "/";
        }
        return "echo " + key + "=$( ( test -d '" + dir + "' && find '" + dir + "' -maxdepth "
                + MAX_ARTIFACT_DEPTH + " -type d -name target ! -writable -print 2>/dev/null | head -1 ) )";
    }

    /**
     * Whether a path can actually start a POSIX probe: same rule as {@link #ancestorChain} (a valid POSIX
     * absolute path starting with /).
     * <p>
     * The rules must match: if the two disagree, an unprobeable path yields a probe item that never gets a
     * result, preflight shows "not probed" yet marks it passed, masking real path config errors (e.g. a
     * drive-letter path configured on a Linux build machine)
     */
    public static boolean isProbeable(String path) {
        if (path == null) {
            return false;
        }
        String normalized = path.trim();
        // The root dir carries nothing injectable, but SAFE_PATH requires at least one segment, so it passes first
        if ("/".equals(normalized)) {
            return true;
        }
        if (!normalized.startsWith("/") || normalized.indexOf('\\') >= 0) {
            return false;
        }
        try {
            CommandValidator.validateDeployDir(normalized);
            return true;
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Whether the executor's shell has POSIX semantics (uname -s reports Linux/Darwin); returns false when unknown, never a failure verdict */
    public static boolean isPosixOs(String os) {
        return os != null && POSIX_OS_PREFIXES.stream().anyMatch(os::startsWith);
    }

    /**
     * Classifies a path against the executor's shell shape: the path alone cannot distinguish "a normal
     * drive-letter path on a Windows build machine" from "a drive-letter path wrongly configured on a Linux
     * machine" — the latter must fail, or build steps would be sent to bash with cmd syntax and fail
     * inexplicably
     *
     * @param os that machine's {@code uname -s} output; pass null or empty when unknown
     */
    public static PathShape classify(String path, String os) {
        if (isProbeable(path)) {
            return PathShape.PROBEABLE;
        }
        if (LocalShell.isWindowsStylePath(path)) {
            return isPosixOs(os) ? PathShape.WINDOWS_ON_POSIX : PathShape.WINDOWS_UNCHECKED;
        }
        return PathShape.ILLEGAL;
    }
}
