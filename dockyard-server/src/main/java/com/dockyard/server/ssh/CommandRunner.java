package com.dockyard.server.ssh;

/**
 * Command execution abstraction: hides the difference between "local execution" and "SSH remote
 * execution"; pipeline steps pick an implementation by execution location.
 * <p>
 * Implementations must match the semantics of {@link SshExecutor#execute}: line-by-line output
 * callback (lines contain no newline character) and the exit code returned when the command ends.
 */
@FunctionalInterface
public interface CommandRunner {

    /**
     * Runs one command.
     *
     * @param command  full command (including prefixes such as cd)
     * @param listener line-by-line output callback
     * @return command exit code
     */
    int run(String command, SshExecutor.LineListener listener) throws Exception;

    /**
     * Runs one command and feeds data via stdin (e.g. docker login password, script text).
     * <p>
     * Data bypasses the command line so it never appears in process arguments or logs; the
     * default implementation does not support stdin and is overridden by concrete executors.
     *
     * @param command  full command (reads input from stdin)
     * @param input    stdin content (may be empty)
     * @param listener line-by-line output callback
     * @return command exit code
     */
    default int runWithInput(String command, byte[] input, SshExecutor.LineListener listener) throws Exception {
        throw new UnsupportedOperationException("The current executor does not support standard input");
    }

    /**
     * Interrupts the currently running command (for task-level cancellation): the local
     * implementation kills the child process, the SSH implementation drops the session.
     * Idempotent; harmless when called while not executing. Default no-op (non-interruptible
     * executors).
     */
    default void abort() {
    }

    /**
     * Interrupts only the command currently executed by the given thread (for step-level
     * timeouts). Parallel step groups share one executor instance; a full abort via
     * {@link #abort()} would kill the processes/sessions of other steps in the same group and
     * report them as failures. The default falls back to a full abort; executors able to locate
     * a thread override this method.
     */
    default void abort(Thread worker) {
        abort();
    }
}
