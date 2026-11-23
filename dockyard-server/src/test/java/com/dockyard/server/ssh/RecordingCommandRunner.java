package com.dockyard.server.ssh;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;

/**
 * Test command runner: records received commands, returns preset exit codes from a queue (the
 * default exit code is used once the queue is exhausted), and delivers preset output lines to
 * the listener (simulating merged stdout/stderr).
 * <p>
 * Replaces mocking SshExecutor directly, verifying how steps assemble commands for "platform
 * host / build machine / target server".
 */
public class RecordingCommandRunner implements CommandRunner {

    private final List<String> commands = new ArrayList<>();
    private final List<String> outputLines = new ArrayList<>();
    private final Deque<Integer> exitCodes = new ArrayDeque<>();
    private int defaultExit = 0;

    /**
     * Appends a preset exit code (consumed in call order).
     */
    public RecordingCommandRunner withExitCodes(Integer... codes) {
        Collections.addAll(exitCodes, codes);
        return this;
    }

    /**
     * Preset output lines: delivered to the listener verbatim on every run (for asserting
     * permission-type failure output).
     */
    public RecordingCommandRunner withOutput(String... lines) {
        Collections.addAll(outputLines, lines);
        return this;
    }

    /**
     * Default exit code used once the queue is exhausted (the default 0 means success).
     */
    public RecordingCommandRunner withDefaultExit(int exit) {
        this.defaultExit = exit;
        return this;
    }

    @Override
    public int run(String command, SshExecutor.LineListener listener) {
        commands.add(command);
        outputLines.forEach(listener);
        Integer exit = exitCodes.poll();
        return exit == null ? defaultExit : exit;
    }

    public List<String> commands() {
        return commands;
    }

    public String last() {
        return commands.isEmpty() ? null : commands.get(commands.size() - 1);
    }

    public boolean isEmpty() {
        return commands.isEmpty();
    }
}
