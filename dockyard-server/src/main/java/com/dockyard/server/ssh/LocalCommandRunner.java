package com.dockyard.server.ssh;

import lombok.extern.slf4j.Slf4j;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * Local command executor (the deploy platform host, i.e. the image build machine).
 * <p>
 * Runs via ProcessBuilder; the shell is chosen by {@link LocalShell} per OS (bash on Linux,
 * Git Bash preferred on Windows with cmd.exe fallback). Supports a working directory and
 * toolchain environment injection (JAVA_HOME, PATH prepending, etc.); stdout/stderr are merged
 * and delivered line by line. Build commands may run long, so no timeout is set here (the task
 * watchdog handles interruption).
 */
@Slf4j
public class LocalCommandRunner implements CommandRunner {

    private final File workDir;
    private final Map<String, String> env;

    /**
     * Child processes currently held by each executing thread; abort locates them by thread:
     * parallel step groups share one executor, and killing processes indiscriminately would kill
     * the commands of other steps in the group and misreport them as failed.
     * Instances derived by {@link #withEnv}/{@link #withWorkDir} share the same registry -
     * steps usually run commands only on derived instances, while the timeout sentinel holds the
     * root executor from the context.
     */
    private final ConcurrentMap<Long, Process> running;

    public LocalCommandRunner() {
        this(null, null);
    }

    public LocalCommandRunner(File workDir, Map<String, String> env) {
        this(workDir, env, new ConcurrentHashMap<>());
    }

    private LocalCommandRunner(File workDir, Map<String, String> env, ConcurrentMap<Long, Process> running) {
        this.workDir = workDir;
        this.env = env == null ? Map.of() : Map.copyOf(env);
        this.running = running;
    }

    /**
     * Derives an executor with extra environment variables (for toolchain injection); the
     * original instance stays unchanged.
     */
    public LocalCommandRunner withEnv(Map<String, String> extraEnv) {
        if (extraEnv == null || extraEnv.isEmpty()) {
            return this;
        }
        Map<String, String> merged = new HashMap<>(this.env);
        merged.putAll(extraEnv);
        return new LocalCommandRunner(workDir, merged, running);
    }

    /**
     * Derives an executor bound to the given working directory.
     */
    public LocalCommandRunner withWorkDir(String path) {
        return new LocalCommandRunner(new File(path), env, running);
    }

    @Override
    public int run(String command, SshExecutor.LineListener listener) throws Exception {
        return runWithInput(command, null, listener);
    }

    /**
     * Runs the command and feeds data via stdin (e.g. docker login password, script text);
     * stdin is closed immediately after writing to trigger EOF.
     */
    @Override
    public int runWithInput(String command, byte[] input, SshExecutor.LineListener listener) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(LocalShell.commandOf(command));
        if (workDir != null) {
            pb.directory(workDir);
        }
        pb.redirectErrorStream(true);
        // Shell compatibility variables first (MSYS conversion is disabled only for docker
        // commands), then the caller-injected toolchain environment so it can override
        putEnvAll(pb, LocalShell.childEnvOf(command));
        if (!env.isEmpty()) {
            putEnvAll(pb, env);
        }
        prependBashCorePath(pb);
        log.info("Local command: {} (workdir {})", CommandLogMask.mask(command), workDir);
        Process process = pb.start();
        long workerKey = Thread.currentThread().getId();
        running.put(workerKey, process);
        try {
            try (OutputStream stdin = process.getOutputStream()) {
                if (input != null && input.length > 0) {
                    stdin.write(input);
                }
            }
            try (InputStream in = process.getInputStream()) {
                readLines(in, listener);
            }
            return process.waitFor();
        } catch (InterruptedException e) {
            // Task cancelled / watchdog / step timeout interruption: kill the child process to
            // avoid leftovers
            process.destroyForcibly();
            throw e;
        } finally {
            running.remove(workerKey);
        }
    }

    /**
     * Aborts all running commands by force-killing the child processes (a process blocked on
     * output-stream reading does not respond to thread interrupts; only process exit unblocks).
     * Used for task-level cancellation - the whole task is stopping anyway, so killing other
     * commands on this executor is acceptable.
     */
    @Override
    public void abort() {
        for (Process process : running.values()) {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
        }
    }

    /**
     * Kills only the child process of the given thread: for step-level timeouts, commands of
     * other parallel steps on the same executor are untouched. Falls back to a full abort when
     * the thread holds no registered process (e.g. stuck in a binary pipe or SFTP), matching the
     * pre-refactor behavior.
     */
    @Override
    public void abort(Thread worker) {
        Process process = running.remove(worker.getId());
        if (process != null) {
            if (process.isAlive()) {
                process.destroyForcibly();
            }
            return;
        }
        abort();
    }

    /**
     * Reads the raw byte stream line by line with adaptive decoding (UTF-8 first, falling back
     * to the local charset). Mixed-encoding output (Git Bash UTF-8 + GBK from Chinese-Windows
     * child JVMs) would otherwise be garbled by a fixed-charset decoder.
     */
    private void readLines(InputStream in, SshExecutor.LineListener listener) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(256);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                emitLine(buf, listener);
            } else {
                buf.write(b);
            }
        }
        if (buf.size() > 0) {
            emitLine(buf, listener);
        }
    }

    /** Strips trailing \r (tolerates \r\n line endings), then decodes and delivers the line */
    private void emitLine(ByteArrayOutputStream buf, SshExecutor.LineListener listener) {
        byte[] raw = buf.toByteArray();
        buf.reset();
        int end = raw.length;
        while (end > 0 && raw[end - 1] == '\r') {
            end -= 1;
        }
        byte[] line = end == raw.length ? raw : Arrays.copyOf(raw, end);
        listener.accept(LocalShell.decodeLine(line));
    }

    /**
     * Under Git Bash mode, prepends the Git core tools directory to PATH: launcher scripts such
     * as mvn depend on uname/dirname/tr. An interactive Git Bash adds usr/bin automatically, but
     * non-interactive invocations do not, so it must be prepended uniformly after the toolchain
     * environment is applied (so it cannot be overridden).
     */
    private void prependBashCorePath(ProcessBuilder pb) {
        String prefix = LocalShell.bashCorePathPrefix();
        if (prefix.isEmpty()) {
            return;
        }
        Map<String, String> childEnv = pb.environment();
        String existing = getEnvIgnoreCase(childEnv, "PATH");
        putEnv(childEnv, "PATH", prefix + (existing == null ? "" : existing));
    }

    /**
     * Overwrites child-process environment variables case-insensitively in bulk.
     * On Windows the ProcessBuilder environment map is a case-sensitive plain HashMap whose
     * inherited key is usually {@code Path}; a direct {@code put("PATH", ...)} would create two
     * keys, the child would use the original one, and the injection would silently fail.
     */
    private static void putEnvAll(ProcessBuilder pb, Map<String, String> vars) {
        for (Map.Entry<String, String> e : vars.entrySet()) {
            putEnv(pb.environment(), e.getKey(), e.getValue());
        }
    }

    /** Overwrites a single environment variable case-insensitively (reuses the existing key name to avoid duplicates) */
    private static void putEnv(Map<String, String> childEnv, String name, String value) {
        String existingKey = childEnv.keySet().stream()
                .filter(k -> k.equalsIgnoreCase(name))
                .findFirst()
                .orElse(name);
        childEnv.put(existingKey, value);
    }

    private static String getEnvIgnoreCase(Map<String, String> childEnv, String name) {
        return childEnv.entrySet().stream()
                .filter(e -> e.getKey().equalsIgnoreCase(name))
                .findFirst()
                .map(Map.Entry::getValue)
                .orElse(null);
    }

    /**
     * Starts a command and returns the process object: stdout stays a raw byte stream (for
     * binary piping, not decoded line by line), while a daemon thread delivers stderr line by
     * line (an undrained buffer would otherwise block the command).
     */
    public Process startBinary(String command, SshExecutor.LineListener stderrListener) throws Exception {
        ProcessBuilder pb = new ProcessBuilder(LocalShell.commandOf(command));
        if (workDir != null) {
            pb.directory(workDir);
        }
        pb.redirectErrorStream(false);
        putEnvAll(pb, LocalShell.childEnvOf(command));
        if (!env.isEmpty()) {
            putEnvAll(pb, env);
        }
        prependBashCorePath(pb);
        log.info("Local binary-stream command: {} (workdir {})", CommandLogMask.mask(command), workDir);
        Process process = pb.start();
        if (stderrListener != null) {
            Thread errReader = new Thread(() -> {
                try (InputStream err = process.getErrorStream()) {
                    readLines(err, line -> stderrListener.accept("[stderr] " + line));
                } catch (IOException e) {
                    log.debug("Local child process stderr read ended: {}", e.getMessage());
                }
            });
            errReader.setDaemon(true);
            errReader.start();
        }
        return process;
    }
}
