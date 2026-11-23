package com.dockyard.server.module.deploy.step;

import java.util.Queue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Command failure message assembly: recognizes permission-type errors in the output and provides actionable fixes
 * <p>
 * A bare "command execution failed (exit code 1)" leaves users with nothing to investigate — historically a
 * {@code mkdir} failing because /home belongs to root was exactly this case: the failure was visible in the
 * logs but nobody knew whether to change the path or the permissions. This class reports the execution
 * location, the original error lines and both fix options together
 */
final class CommandFailure {

    /** Permission-type error signatures (covers POSIX originals, CJK locales and Windows cmd) */
    private static final Pattern PERMISSION = Pattern.compile(
            "权限不够|权限不足|拒绝访问|只读文件系统|Permission denied|Operation not permitted"
                    + "|Access is denied|access denied|read-only file system|EACCES",
            Pattern.CASE_INSENSITIVE);

    /**
     * "Stale build artifact cannot be deleted" errors (Maven clean / Gradle / npm)
     * <p>
     * These tools give no reason: on POSIX a failed {@code File.delete()} silently returns false (neither
     * EACCES nor ENOENT), so the log only shows Failed to delete with no permission wording at all and the
     * PERMISSION pattern above never matches
     */
    private static final Pattern STALE_ARTIFACT = Pattern.compile(
            "Failed to delete|Could not delete|Failed to clean project",
            Pattern.CASE_INSENSITIVE);

    /** The concrete path given inside the delete-failure error */
    private static final Pattern DELETE_TARGET = Pattern.compile(
            "(?:Failed to delete|Could not delete)\\s+(\\S+)");

    /** Max error lines kept: more adds no diagnostic value and would overflow the task errorMsg */
    private static final int MAX_LINES = 3;

    /** Max length of a single line */
    private static final int MAX_LINE_LENGTH = 160;

    private CommandFailure() {
    }

    /**
     * Collects one output line: enqueued only when it matches a permission or stale-artifact signature (output
     * arrives via callback threads, so the caller must pass a concurrency-safe queue)
     */
    static void collect(Queue<String> hits, String line) {
        if (line == null || hits.size() >= MAX_LINES
                || (!PERMISSION.matcher(line).find() && !STALE_ARTIFACT.matcher(line).find())) {
            return;
        }
        String trimmed = keepFromDeleteTarget(line.trim());
        hits.add(trimmed.length() > MAX_LINE_LENGTH ? trimmed.substring(0, MAX_LINE_LENGTH) + "..." : trimmed);
    }

    /**
     * For over-long delete errors keeps only the tail starting at {@code Failed to delete <path>}: Maven packs
     * the lead-in and the path onto one line (~180 chars), so truncating from the start would cut off the only
     * piece of information that locates the artifact
     */
    private static String keepFromDeleteTarget(String line) {
        if (line.length() <= MAX_LINE_LENGTH) {
            return line;
        }
        Matcher matcher = DELETE_TARGET.matcher(line);
        return matcher.find() && matcher.start() > 0 ? line.substring(matcher.start()) : line;
    }

    /**
     * Assembles the failure message: with no permission clue keeps the plain copy (exit code only); with a clue
     * appends the execution location and the fix options
     *
     * @param location execution location description (e.g. "build machine xxx (ubuntu@10.0.0.1:22)"), may be null
     */
    static String message(int exit, Queue<String> hits, String location) {
        StringBuilder msg = new StringBuilder("Command execution failed (exit code ").append(exit).append(")");
        if (hits.isEmpty()) {
            return msg.toString();
        }
        // The two causes need completely different fixes: the former means the directory itself is not writable,
        // the latter means the workspace is fine but stale artifacts are owned by someone other than the run user
        boolean staleArtifact = hits.stream().anyMatch(line -> STALE_ARTIFACT.matcher(line).find());
        msg.append(staleArtifact ? ", likely stale build artifacts in the workspace that cannot be deleted (owned by a user other than the run user)"
                : ", likely insufficient permissions");
        if (location != null && !location.isBlank()) {
            msg.append(", execution location: ").append(location);
        }
        msg.append(": ").append(String.join(" / ", hits));
        if (staleArtifact) {
            String target = targetOf(hits);
            msg.append("; build tools give no reason when deleting an existing artifact (a failed delete on POSIX just silently returns false). "
                    + "The most common cause is one workspace shared by multiple services where someone built with container mode (root writes target inside the container) "
                    + "or ran sudo mvn on the machine");
            msg.append(target.isEmpty() ? "; delete those artifact directories as root on that machine and retry"
                    : "; delete it as root on that machine first (e.g. sudo rm -rf '" + target + "') and retry");
            return msg.toString();
        }
        msg.append("; switch to a directory writable by the run user, or pre-create the directory on that machine and grant it to the run user");
        return msg.toString();
    }

    /**
     * Extracts the undeletable path from an error line: the whole line is truncated to {@link #MAX_LINE_LENGTH},
     * and the path is the only piece of information that locates which module's artifact it is, so it must be
     * extracted separately and echoed in full
     */
    private static String targetOf(Queue<String> hits) {
        for (String hit : hits) {
            Matcher matcher = DELETE_TARGET.matcher(hit);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return "";
    }
}
