package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.domain.entity.DeployServer;
import lombok.RequiredArgsConstructor;

import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;

/**
 * Step executor base class: shared command execution and parameter parsing
 */
@RequiredArgsConstructor
public abstract class AbstractStepExecutor implements StepExecutor {

    /** For failure hints: execution location for build steps when no build machine is configured (same semantics as {@code StepContext#buildLocation}) */
    protected static final String PLATFORM_LOCATION = "platform host";

    protected final CredentialCipher cipher;

    /**
     * Resolves a config value: placeholder substitution then returns
     */
    protected String resolve(String raw, StepContext ctx, String fieldName) {
        return StepVariableResolver.resolve(raw, ctx);
    }

    /**
     * Resolves and validates a remote absolute path
     */
    protected String resolvePath(String raw, StepContext ctx, String fieldName) {
        String path = StepVariableResolver.resolve(raw, ctx);
        CommandValidator.validateDeployDir(path);
        return path;
    }

    /**
     * Decrypts a sensitive config field
     */
    protected String decryptSecret(String raw) {
        return StepVariableResolver.decryptSecret(raw, cipher);
    }

    /**
     * Command prefix that enters the working dir.
     * <p>
     * The remote execution channel (SSH exec) has no working-dir concept — commands start in the login
     * user's home, and only the platform host (ProcessBuilder) can set it directly, so remote execution
     * must cd explicitly; logging the dir without cd would run build commands in the home dir
     * (Maven then reports "Could not find the selected project in the reactor", hiding the real cause).
     * <p>
     * The POSIX branch cannot be {@code cd ws && command}: the toolchain export prefix ends with a
     * semicolon, {@code &&} only guards the first export that follows, later commands would still run in
     * the home dir, so a failed cd terminates the session with the reason printed; Windows drive-letter
     * paths follow cmd syntax (/d required across drives), and the cmd toolchain prefix chains with
     * {@code &&} itself, so a failed cd stops the whole line
     *
     * @param remote whether running on a remote machine: the remote shell is unknown, syntax is chosen by
     *               path shape (same convention as {@code GitCheckoutStep#checkoutCommand}); the platform
     *               host follows its actual shell
     */
    protected static String changeDirPrefix(String dir, boolean remote) {
        String ws = dir.trim();
        if (LocalShell.isWindowsStylePath(ws) && (remote || LocalShell.isCmdMode())) {
            return "cd /d " + LocalShell.cmdQuote(ws.replace('/', '\\')) + " && ";
        }
        return "cd " + LocalShell.posixQuote(ws) + " || { echo "
                + LocalShell.posixQuote(">>> Failed to enter the workspace dir: " + ws) + "; exit 1; }; ";
    }

    /**
     * Runs a command on the platform host (the local build machine): prints the command (may show a
     * sanitized display version), streams output live, throws on non-zero exit
     */
    protected void runLocal(StepContext ctx, TaskLogSink sink, String command, String display) throws Exception {
        runCommand(ctx.localRunner(), sink, command, display, PLATFORM_LOCATION);
    }

    /**
     * Runs a command on the build machine (equivalent to the platform host when none is configured)
     */
    protected void runBuild(StepContext ctx, TaskLogSink sink, String command, String display) throws Exception {
        runCommand(ctx.buildRunner(), sink, command, display, ctx.buildLocation());
    }

    /**
     * Runs a command on the build machine feeding data via stdin (e.g. an inline Dockerfile read through
     * docker build -f -)
     * <p>
     * A null/empty input is equivalent to {@link #runBuild(StepContext, TaskLogSink, String, String)}
     */
    protected void runBuild(StepContext ctx, TaskLogSink sink, String command, String display,
                           byte[] input) throws Exception {
        runCommandWithInput(ctx.buildRunner(), sink, command, input, display, ctx.buildLocation());
    }

    /**
     * Picks the runner by execution location: local-platform host, build-build machine, target-target server
     */
    protected CommandRunner runnerOf(StepContext ctx, String where) {
        if ("build".equals(where)) {
            return ctx.buildRunner();
        }
        if ("target".equals(where)) {
            return ctx.remoteRunner();
        }
        return ctx.localRunner();
    }

    /**
     * Runs a command on the target server (SSH session established lazily)
     */
    protected void runRemote(StepContext ctx, TaskLogSink sink, String command, String display) throws Exception {
        runCommand(ctx.remoteRunner(), sink, command, display, targetLocation(ctx));
    }

    /**
     * Runs a command: prints it (may show a sanitized display version), streams output live, throws on
     * non-zero exit
     */
    protected void runCommand(CommandRunner runner, TaskLogSink sink, String command, String display) throws Exception {
        runCommand(runner, sink, command, display, null);
    }

    /**
     * Runs a command, throwing actionable failure info with the execution location and a fix path.
     * <p>
     * While streaming output line by line, permission-type errors are collected on the fly (the full log
     * is never cached; long task logs reach tens of thousands of lines), avoiding a bare
     * "command failed (exit code 1)" with nothing to troubleshoot
     *
     * @param location execution-location description; may be null (omitted from the hint)
     */
    protected void runCommand(CommandRunner runner, TaskLogSink sink, String command, String display,
                              String location) throws Exception {
        sink.append("$ " + (display != null ? display : command));
        Queue<String> hits = new ConcurrentLinkedQueue<>();
        int exit = runner.run(command, line -> {
            sink.append(line);
            CommandFailure.collect(hits, line);
        });
        if (exit != 0) {
            throw new IllegalStateException(CommandFailure.message(exit, hits, location));
        }
    }

    /**
     * Runs a command and streams output (the caller prints the command line itself): fits build/script
     * commands executed one by one; failure info matches {@link #runCommand} and appends the failing command
     */
    protected void runChecked(CommandRunner runner, TaskLogSink sink, String command, String location) throws Exception {
        Queue<String> hits = new ConcurrentLinkedQueue<>();
        int exit = runner.run(command, line -> {
            sink.append(line);
            CommandFailure.collect(hits, line);
        });
        if (exit != 0) {
            throw new IllegalStateException(CommandFailure.message(exit, hits, location) + ": " + command);
        }
    }

    /**
     * Runs a command reading input from stdin (passwords/script text never pass through the command line);
     * the log shows only the sanitized display version
     */
    protected void runCommandWithInput(CommandRunner runner, TaskLogSink sink, String command,
                                       byte[] input, String display) throws Exception {
        runCommandWithInput(runner, sink, command, input, display, null);
    }

    /**
     * Same as above, with an optional execution location (for failure hints)
     */
    protected void runCommandWithInput(CommandRunner runner, TaskLogSink sink, String command,
                                       byte[] input, String display, String location) throws Exception {
        sink.append("$ " + (display != null ? display : command));
        Queue<String> hits = new ConcurrentLinkedQueue<>();
        int exit = runner.runWithInput(command, input, line -> {
            sink.append(line);
            CommandFailure.collect(hits, line);
        });
        if (exit != 0) {
            throw new IllegalStateException(CommandFailure.message(exit, hits, location));
        }
    }

    /**
     * Target-server location description (for failure hints): when the built-in platform-host record has
     * no SSH info, only the name is shown
     */
    protected static String targetLocation(StepContext ctx) {
        DeployServer server = ctx.server();
        if (server == null) {
            return "target server";
        }
        if (server.getSshUser() == null || server.getHost() == null) {
            return "target server " + server.getName();
        }
        return "target server " + server.getName() + " (" + server.getSshUser() + "@" + server.getHost()
                + ":" + server.getSshPort() + ")";
    }
}
