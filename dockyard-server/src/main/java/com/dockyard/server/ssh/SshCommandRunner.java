package com.dockyard.server.ssh;

import com.dockyard.server.domain.entity.DeployServer;
import com.jcraft.jsch.Channel;
import com.jcraft.jsch.Session;

import java.io.File;
import java.io.InputStream;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.LongConsumer;

/**
 * SSH remote command executor (target server / build machine) holding a lazily created session.
 * <p>
 * The SSH connection is established lazily on the first command - pure build pipelines (all
 * steps on the local host) do not depend on the target server being reachable; the onOpen
 * callback emits connection logs at first establishment.
 */
public class SshCommandRunner implements CommandRunner, AutoCloseable {

    private final SshExecutor sshExecutor;
    private final DeployServer server;
    private final String plainCredential;
    private final Runnable onOpen;

    /**
     * Command channels currently held by each executing thread. Step-level timeouts disconnect
     * only the channel of their own thread: parallel step groups share one session, and
     * disconnecting the session would interrupt the commands of other steps in the group and
     * misreport them as failures.
     */
    private final ConcurrentMap<Long, Channel> runningChannels = new ConcurrentHashMap<>();

    private Session session;

    public SshCommandRunner(SshExecutor sshExecutor, DeployServer server,
                            String plainCredential, Runnable onOpen) {
        this.sshExecutor = sshExecutor;
        this.server = server;
        this.plainCredential = plainCredential;
        this.onOpen = onOpen;
    }

    /**
     * Returns the session (established on first call, with the onOpen callback).
     */
    private synchronized Session session() throws Exception {
        if (session == null) {
            if (onOpen != null) {
                onOpen.run();
            }
            session = sshExecutor.openSession(server, plainCredential);
        }
        return session;
    }

    @Override
    public int run(String command, SshExecutor.LineListener listener) throws Exception {
        return runWithInput(command, null, listener);
    }

    /**
     * Runs the command and feeds data via stdin (passwords, script text, etc. - never the
     * command line).
     */
    @Override
    public int runWithInput(String command, byte[] input, SshExecutor.LineListener listener) throws Exception {
        long workerKey = Thread.currentThread().getId();
        try {
            return sshExecutor.execute(session(), command, input, listener,
                    channel -> runningChannels.put(workerKey, channel));
        } finally {
            runningChannels.remove(workerKey);
        }
    }

    /**
     * Uploads a file to the target server (parent directories are created automatically), used
     * for deploy-file delivery.
     */
    public void uploadFile(String remotePath, byte[] content) throws Exception {
        sshExecutor.uploadFile(session(), remotePath, content);
    }

    /**
     * Uploads a local file to the remote host (SFTP), used for direct image package transfer.
     *
     * @param onBytes invoked per transferred byte chunk; null disables accounting
     */
    public void uploadLocalFile(String remotePath, File localFile, LongConsumer onBytes) throws Exception {
        sshExecutor.uploadFile(session(), remotePath, localFile, onBytes);
    }

    /**
     * Downloads a remote file to the local host (SFTP), used to relay image packages from remote
     * build machines.
     *
     * @param onBytes invoked per read chunk; null disables accounting
     */
    public void downloadFile(String remotePath, File localFile, LongConsumer onBytes) throws Exception {
        sshExecutor.downloadFile(session(), remotePath, localFile, onBytes);
    }

    /**
     * Opens a binary output channel for the remote command (stdout stays a raw byte stream).
     */
    public SshExecutor.BinaryChannel openBinaryChannel(String command, SshExecutor.LineListener listener)
            throws Exception {
        return sshExecutor.openBinaryChannel(session(), command, listener);
    }

    /**
     * Binary pipe execution: source is streamed into the remote stdin (EOF is sent automatically
     * when source reaches EOF).
     *
     * @return command exit code
     */
    public int pipeInto(String command, InputStream source, SshExecutor.LineListener listener) throws Exception {
        long workerKey = Thread.currentThread().getId();
        try {
            return sshExecutor.pipeInto(session(), command, source, listener,
                    channel -> runningChannels.put(workerKey, channel));
        } finally {
            runningChannels.remove(workerKey);
        }
    }

    /**
     * Aborts all running commands on this executor by disconnecting the session (a read blocked
     * on the output stream does not respond to thread interrupts; the disconnect unblocks it).
     * The next command re-establishes the connection via session(). Used for task-level
     * cancellation - the whole task is stopping anyway, so affecting other steps of the session
     * is acceptable.
     */
    @Override
    public synchronized void abort() {
        close();
    }

    /**
     * Disconnects only the channel of the given thread. A disconnected channel makes its
     * stdout/stderr hit EOF, which is enough to unblock the reader - the session stays intact.
     * Unregistered paths such as SFTP/binary channels have no individually interruptible handle
     * and fall back to disconnecting the session (matching the pre-refactor behavior; the other
     * steps of that session fail together, which is acceptable since they could not be cancelled
     * precisely anyway).
     */
    @Override
    public void abort(Thread worker) {
        Channel channel = runningChannels.remove(worker.getId());
        if (channel != null) {
            channel.disconnect();
            return;
        }
        abort();
    }

    @Override
    public synchronized void close() {
        runningChannels.clear();
        if (session != null) {
            session.disconnect();
            session = null;
        }
    }
}
