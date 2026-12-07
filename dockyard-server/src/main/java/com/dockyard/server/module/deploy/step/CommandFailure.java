package com.dockyard.server.module.deploy.step;

import java.util.List;
import java.util.Queue;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Command failure message assembly: recognizes known failure signatures in the output and provides actionable fixes
 * <p>
 * A bare "command execution failed (exit code 1)" leaves users with nothing to investigate — historically a
 * {@code mkdir} failing because /home belongs to root was exactly this case: the failure was visible in the
 * logs but nobody knew whether to change the path or the permissions. This class reports the execution
 * location, the original error lines and the fix options for whichever signature matched
 * <p>
 * Three signatures, three different fixes: the directory itself is not writable, a stale artifact cannot be
 * deleted, and a git repository is owned by someone other than the user running git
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

    /**
     * git's repository-ownership check (added after CVE-2022-24765, git 2.35.2+): any command touching a repo
     * owned by someone other than the effective user aborts with exit 128 and wording that carries no
     * permission keyword, so {@link #PERMISSION} never matches it. The message embeds the repository path,
     * which is what makes both fixes quotable verbatim
     */
    private static final Pattern DUBIOUS_OWNER = Pattern.compile(
            "dubious ownership in repository at '([^']+)'",
            Pattern.CASE_INSENSITIVE);

    /**
     * The SSH login user inside a location description ({@code build machine x (ubuntu@10.0.0.1:22)}):
     * that user is exactly the account git runs as, so {@code --global} config and {@code chown} must target it
     */
    private static final Pattern LOCATION_USER = Pattern.compile("\\(([^@()]+)@[^()]*\\)");

    /** Max error lines kept: more adds no diagnostic value and would overflow the task errorMsg */
    private static final int MAX_LINES = 3;

    /** Max length of a single line */
    private static final int MAX_LINE_LENGTH = 160;

    private CommandFailure() {
    }

    /**
     * Collects one output line: enqueued only when it matches a permission, stale-artifact or git-ownership
     * signature (output arrives via callback threads, so the caller must pass a concurrency-safe queue).
     * Duplicates are dropped: one checkout chain repeats the same fatal twice
     * ({@code (git remote add || git remote set-url)}), and echoing it back twice adds nothing to the message
     */
    static void collect(Queue<String> hits, String line) {
        if (line == null || hits.size() >= MAX_LINES
                || (!PERMISSION.matcher(line).find() && !STALE_ARTIFACT.matcher(line).find()
                        && !DUBIOUS_OWNER.matcher(line).find())) {
            return;
        }
        String trimmed = keepInformativeTail(line);
        String hit = trimmed.length() > MAX_LINE_LENGTH ? trimmed.substring(0, MAX_LINE_LENGTH) + "..." : trimmed;
        if (!hits.contains(hit)) {
            hits.add(hit);
        }
    }

    /**
     * For over-long errors keeps the tail starting at the matched marker: the trailing path is the only piece
     * of information that locates which artifact or repository is meant, so truncating from the line start
     * would cut the one thing the hint needs
     */
    private static String keepInformativeTail(String line) {
        String value = line.trim();
        if (value.length() <= MAX_LINE_LENGTH) {
            return value;
        }
        for (Pattern marker : List.of(DELETE_TARGET, DUBIOUS_OWNER)) {
            Matcher matcher = marker.matcher(value);
            if (matcher.find() && matcher.start() > 0) {
                return value.substring(matcher.start());
            }
        }
        return value;
    }

    /**
     * Assembles the failure message: with no recognized clue keeps the plain copy (exit code only); with a clue
     * appends the execution location and the fix options for that cause
     *
     * @param location execution location description (e.g. "build machine xxx (ubuntu@10.0.0.1:22)"), may be null
     */
    static String message(int exit, Queue<String> hits, String location) {
        StringBuilder msg = new StringBuilder("Command execution failed (exit code ").append(exit).append(")");
        if (hits.isEmpty()) {
            return msg.toString();
        }
        // The three causes need completely different fixes: an unwritable directory is changed, a stale artifact
        // is deleted, an ownership mismatch is either chowned or exempted. The git wording carries no permission
        // keyword at all, so the three never overlap; the repository path is the most specific signal and wins
        String repo = dubiousRepository(hits);
        boolean staleArtifact = hits.stream().anyMatch(line -> STALE_ARTIFACT.matcher(line).find());
        msg.append(repo != null ? ", likely the git repository is owned by a different user than the one running git"
                : staleArtifact ? ", likely stale build artifacts in the workspace that cannot be deleted (owned by a user other than the run user)"
                        : ", likely insufficient permissions");
        if (location != null && !location.isBlank()) {
            msg.append(", execution location: ").append(location);
        }
        msg.append(": ").append(String.join(" / ", hits));
        if (repo != null) {
            appendDubiousOwnerHint(msg, repo, runnerUser(location));
            return msg.toString();
        }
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

    /**
     * Extracts the repository path git named in its ownership error (null when no hit carries that error);
     * echoed back in full so the fix commands are copy-pasteable
     */
    private static String dubiousRepository(Queue<String> hits) {
        for (String hit : hits) {
            Matcher matcher = DUBIOUS_OWNER.matcher(hit);
            if (matcher.find()) {
                return matcher.group(1);
            }
        }
        return null;
    }

    /**
     * The account git runs as, read off the execution location ({@code platform host} carries none → null)
     */
    private static String runnerUser(String location) {
        if (location == null) {
            return null;
        }
        Matcher matcher = LOCATION_USER.matcher(location);
        return matcher.find() ? matcher.group(1) : null;
    }

    /**
     * Ownership-error hint: name the mismatch, then both fixes with the real path and (when known) the real
     * account filled in. The per-user caveat is included because it is the trap that makes users report the
     * fix as "I ran it and nothing changed" — {@code --global} lands in the invoking account's gitconfig, and a
     * container-deployed platform runs git as the container user whose uid rarely matches a mounted host path
     */
    private static void appendDubiousOwnerHint(StringBuilder msg, String repo, String runUser) {
        msg.append("; git refuses to touch a repository owned by someone else (the ownership check git added"
                + " after CVE-2022-24765). Check who owns it: ls -ld '").append(repo).append("'");
        if (runUser != null) {
            msg.append(", git runs as '").append(runUser).append("' on this machine (taken from the execution location)");
        }
        // Prose can name the account when the location carries it; a command line must not guess, so chown
        // keeps a placeholder rather than emitting a user that may not exist on that machine
        String asUser = runUser == null ? "the user running git" : "'" + runUser + "'";
        msg.append("; either exempt the directory as ").append(asUser)
                .append(": git config --global --add safe.directory '").append(repo).append("'")
                .append(", or hand it over: sudo chown -R ")
                .append(runUser == null ? "<run user>" : asUser)
                .append(" '").append(repo).append("'");
        msg.append(" (safe.directory is per-user, so set it under the account that actually runs git — configuring"
                + " it as root while git runs as a normal user changes nothing; when the platform itself runs in a"
                + " container, that account is the container user, not the host one)");
    }
}
