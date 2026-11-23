package com.dockyard.server.ssh;

import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.domain.entity.DeployServer;
import com.jcraft.jsch.Channel;
import com.jcraft.jsch.ChannelExec;
import com.jcraft.jsch.ChannelSftp;
import com.jcraft.jsch.JSch;
import com.jcraft.jsch.Session;
import com.jcraft.jsch.SftpException;
import com.jcraft.jsch.SftpProgressMonitor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.BufferedReader;
import java.io.File;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Properties;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * SSH command executor (based on JSch).
 * <p>
 * Supports line-by-line streaming of stdout/stderr (real-time callbacks) and returns the exit
 * code when the command ends. Sessions are created per call and closed by the caller
 * ({@link Session} implements AutoCloseable).
 */
@Slf4j
@Component
public class SshExecutor {

    private static final String CONNECT_OK_MARK = "dockyard-connect-ok";

    private final JenkinsProperties properties;

    public SshExecutor(JenkinsProperties properties) {
        this.properties = properties;
    }

    /**
     * Line-by-line output callback.
     */
    @FunctionalInterface
    public interface LineListener extends Consumer<String> {
        @Override
        void accept(String line);
    }

    /**
     * Opens an SSH session (password or private-key authentication).
     *
     * @param server          server configuration
     * @param plainCredential credential plain text (password or private key content)
     */
    public Session openSession(DeployServer server, String plainCredential) throws Exception {
        JSch jsch = new JSch();
        if ("private_key".equals(server.getAuthType())) {
            // Private-key authentication (no passphrase scenario; passphrases are not supported yet)
            byte[] privateKey = plainCredential.getBytes(StandardCharsets.UTF_8);
            jsch.addIdentity("dockyard-key", privateKey, null, null);
        }

        Session session = jsch.getSession(server.getSshUser(), server.getHost(), server.getSshPort());
        if ("password".equals(server.getAuthType())) {
            session.setPassword(plainCredential);
        }
        Properties config = new Properties();
        config.put("StrictHostKeyChecking", "no");
        config.put("PreferredAuthentications", "publickey,password,keyboard-interactive");
        session.setConfig(config);
        session.setServerAliveInterval(properties.getSshKeepAliveInterval() * 1000);
        session.connect(properties.getSshConnectTimeout());
        return session;
    }

    /**
     * Connectivity test: runs echo and validates the output.
     *
     * @return true when the connection works
     */
    public boolean testConnection(DeployServer server, String plainCredential) {
        Session session = null;
        try {
            session = openSession(server, plainCredential);
            StringBuilder output = new StringBuilder();
            int exitCode = execute(session, "echo " + CONNECT_OK_MARK, output::append);
            return exitCode == 0 && output.toString().contains(CONNECT_OK_MARK);
        } catch (Exception e) {
            log.warn("SSH connectivity test failed: {}@{}:{}", server.getSshUser(), server.getHost(), server.getSshPort(), e);
            return false;
        } finally {
            if (session != null) {
                session.disconnect();
            }
        }
    }

    /**
     * Executes a command on the given session, delivering stdout/stderr line by line
     * (stderr lines get an [stderr] prefix).
     *
     * @return command exit code
     */
    public int execute(Session session, String command, LineListener lineListener) throws Exception {
        return execute(session, command, null, lineListener);
    }

    /**
     * Executes a command on the given session and feeds data via stdin (passwords, script text,
     * etc. - never the command line).
     *
     * @param input stdin content; null means no input
     * @return command exit code
     */
    public int execute(Session session, String command, byte[] input, LineListener lineListener) throws Exception {
        return execute(session, command, input, lineListener, null);
    }

    /**
     * Executes a command on the given session, optionally handing the connected channel back to
     * the caller.
     * <p>
     * The hand-back serves {@link SshCommandRunner#abort(Thread)}: parallel step groups share one
     * session, and a step-level timeout must disconnect only its own channel, never the session.
     *
     * @param onConnected callback after channel connect and before output reading; null when the
     *                    caller does not care
     */
    public int execute(Session session, String command, byte[] input, LineListener lineListener,
                       Consumer<Channel> onConnected) throws Exception {
        ChannelExec channel = null;
        try {
            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(command);
            channel.setInputStream(input == null ? null : new java.io.ByteArrayInputStream(input));
            channel.setErrStream(null);
            channel.setPty(false);

            InputStream stdout = channel.getInputStream();
            InputStream stderr = channel.getErrStream();
            channel.connect(properties.getSshConnectTimeout());
            if (onConnected != null) {
                onConnected.accept(channel);
            }

            // stderr is read on a separate thread to avoid a deadlock on a full buffer
            Thread errReader = new Thread(() -> readLines(stderr, line ->
                    lineListener.accept("[stderr] " + line)));
            errReader.setDaemon(true);
            errReader.start();

            readLines(stdout, lineListener);

            while (!channel.isClosed()) {
                Thread.sleep(100);
            }
            return channel.getExitStatus();
        } finally {
            if (channel != null) {
                channel.disconnect();
            }
        }
    }

    /**
     * Whether the remote default shell has POSIX semantics ({@code uname -s} is executable and
     * outputs Linux/Darwin).
     * <p>
     * Windows build machines return false: with the OpenSSH default shell being cmd/PowerShell,
     * uname cannot run at all; with Git for Windows installed, uname outputs MINGW/CYGWIN which
     * is still not the target semantics. Callers branch between POSIX and PowerShell scripts on
     * this to avoid sending bash syntax to cmd (the command's own error output and exit code are
     * always ignored and do not affect the verdict).
     */
    public boolean hasPosixShell(Session session) {
        try {
            List<String> lines = new ArrayList<>();
            execute(session, "uname -s", lines::add);
            return lines.stream().anyMatch(line -> line != null
                    && (line.contains("Linux") || line.contains("Darwin")));
        } catch (Exception e) {
            log.debug("Remote shell type detection failed; treating as non-POSIX: {}", e.getMessage());
            return false;
        }
    }

    /** Command that runs a PowerShell script on a Windows build machine: the script body goes through stdin, avoiding command-line quoting */
    public static final String WINDOWS_POWER_SHELL_COMMAND =
            "powershell -NoProfile -ExecutionPolicy Bypass -Command -";

    /**
     * Builds the stdin payload for {@link #WINDOWS_POWER_SHELL_COMMAND}: the script is Base64
     * encoded and assembled into a [single-line] decode-and-execute (iex) statement.
     * <p>
     * Two findings decided this design:
     * <ul>
     *   <li>Multi-line scripts cannot go through stdin directly: powershell.exe under
     *       {@code -Command -} parses incrementally line by line, and skipped blocks (function
     *       bodies, foreach bodies) are silently discarded at EOF (zero output in practice)</li>
     *   <li>The script also cannot go through {@code -EncodedCommand} on the command line: the
     *       Base64 of a multi-line scan script reaches 10KB, exceeding cmd's 8191-character
     *       command-line limit (the cmd /c path is mandatory when the default shell is cmd)</li>
     * </ul>
     * The single-line stdin payload has no length limit, and the script text is decoded as
     * UTF-8, unaffected by the session code page.
     */
    public static byte[] powerShellInput(String script) {
        String encoded = Base64.getEncoder().encodeToString(script.getBytes(StandardCharsets.UTF_8));
        String line = "$OutputEncoding=[System.Text.Encoding]::UTF8;"
                + "iex([System.Text.Encoding]::UTF8.GetString([System.Convert]::FromBase64String('"
                + encoded + "')))\n";
        return line.getBytes(StandardCharsets.US_ASCII);
    }

    /**
     * One-shot execution (creates and closes its own session), suitable for short commands such
     * as connectivity tests.
     */
    public int executeOnce(DeployServer server, String plainCredential, String command,
                           LineListener lineListener) throws Exception {
        Session session = null;
        try {
            session = openSession(server, plainCredential);
            return execute(session, command, lineListener);
        } finally {
            if (session != null) {
                session.disconnect();
            }
        }
    }

    /**
     * Uploads a file to the remote host (parent directories are created automatically, existing
     * files are overwritten), used for deploy-file delivery.
     *
     * @param remotePath absolute remote path (the caller must have validated the path whitelist)
     * @param content    file content (caller encodes as UTF-8)
     */
    public void uploadFile(Session session, String remotePath, byte[] content) throws Exception {
        ensureRemoteDir(session, remotePath);
        ChannelSftp sftp = null;
        try {
            sftp = (ChannelSftp) session.openChannel("sftp");
            sftp.connect(properties.getSshConnectTimeout());
            sftp.put(new java.io.ByteArrayInputStream(content), remotePath);
        } catch (SftpException e) {
            throw new IOException(describeUploadFailure(session, remotePath, e), e);
        } finally {
            if (sftp != null) {
                sftp.disconnect();
            }
        }
    }

    /**
     * Uploads a local file to the remote host (SFTP, parent directories created automatically),
     * used for large files such as image packages.
     *
     * @param remotePath absolute remote path
     * @param localFile  local file (must exist)
     * @param onBytes    invoked per transferred byte chunk; null disables accounting - without
     *                   it, a several-hundred-MB image package means minutes of silent logs and
     *                   the user cannot tell "still transferring" from "hung"
     */
    public void uploadFile(Session session, String remotePath, File localFile, LongConsumer onBytes)
            throws Exception {
        ensureRemoteDir(session, remotePath);
        ChannelSftp sftp = null;
        try {
            sftp = (ChannelSftp) session.openChannel("sftp");
            sftp.connect(properties.getSshConnectTimeout());
            // The monitor can only be passed via the put overload (ChannelSftp has no
            // setProgressMonitor), and different JSch versions tolerate a null monitor in that
            // overload inconsistently, so without accounting we use the original two-arg version;
            // the mode is explicitly OVERWRITE, matching the two-arg default, and must not become APPEND
            if (onBytes == null) {
                sftp.put(localFile.getAbsolutePath(), remotePath);
            } else {
                sftp.put(localFile.getAbsolutePath(), remotePath, byteMonitor(onBytes), ChannelSftp.OVERWRITE);
            }
        } catch (SftpException e) {
            throw new IOException(describeUploadFailure(session, remotePath, e), e);
        } finally {
            if (sftp != null) {
                sftp.disconnect();
            }
        }
    }

    /**
     * SFTP progress-monitor adapter: forwards only the byte count of each chunk to the caller;
     * everything else is left untouched.
     * <p>
     * count always returns true: in JSch, returning false cancels the transfer, and the cancel
     * decision belongs to the caller's dead-link detection (which unblocks by disconnecting the
     * session) - it must not be buried inside a counting callback.
     */
    private static SftpProgressMonitor byteMonitor(LongConsumer onBytes) {
        return new SftpProgressMonitor() {
            @Override
            public void init(int op, String src, String dest, long max) {
                // The total is an estimate on the JSch side; never used for percentage computation
            }

            @Override
            public boolean count(long bytes) {
                onBytes.accept(bytes);
                return true;
            }

            @Override
            public void end() {
                // The closing line is logged by the caller (the step); nothing to do here
            }
        };
    }

    /**
     * On upload failure, attaches ownership/permission diagnostics for the login user and the
     * target directory/existing file: the typical cause of Permission denied is the deploy
     * directory or an old file owned by another user (e.g. a manual root deployment). Putting
     * the ownership info straight into the task failure log saves a manual login-and-inspect.
     */
    private String describeUploadFailure(Session session, String remotePath, SftpException e) {
        StringBuilder msg = new StringBuilder("SFTP write failed: ").append(remotePath)
                .append(" (").append(e.getMessage())
                .append(", login user ").append(session.getUserName()).append(")");
        try {
            String dir = remotePath.substring(0, remotePath.lastIndexOf('/'));
            StringBuilder diag = new StringBuilder();
            int code = execute(session,
                    "ls -ld '" + dir + "'; ls -l '" + remotePath + "' 2>/dev/null", diag::append);
            if (code == 0 && diag.length() > 0) {
                msg.append("; target ownership: ").append(diag.toString().trim().replace('\n', ';'))
                        .append(". The directory or an existing old file must be writable by the login user;"
                                + " when owned by another user, chown it or delete the old file first");
            }
        } catch (Exception ignored) {
            // A failing diagnostic command does not affect reporting the original error
        }
        return msg.toString();
    }

    /**
     * Downloads a remote file to the local host (SFTP, overwrite), used to relay image packages
     * from remote build machines.
     *
     * @param onBytes invoked per read chunk; null disables accounting
     */
    public void downloadFile(Session session, String remotePath, File localFile, LongConsumer onBytes)
            throws Exception {
        ChannelSftp sftp = null;
        try {
            sftp = (ChannelSftp) session.openChannel("sftp");
            sftp.connect(properties.getSshConnectTimeout());
            // Download bytes only count as transferred when the local side has read them, hence
            // the interception on the copy loop; no JSch monitor is attached: whether it fires
            // for this returned-stream get is version-dependent
            try (InputStream in = counting(sftp.get(remotePath), onBytes)) {
                Files.copy(in, localFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            if (sftp != null) {
                sftp.disconnect();
            }
        }
    }

    /**
     * Wraps the download stream with per-chunk counting; returns the original stream unchanged
     * when accounting is disabled, avoiding one extra copy.
     * <p>
     * Both read entries must be intercepted: blocking only the block read would let byte-by-byte
     * reads go through {@link java.io.FilterInputStream#read()} straight to the underlying stream,
     * leaving the counter silently at 0.
     */
    static InputStream counting(InputStream in, LongConsumer onBytes) {
        if (onBytes == null) {
            return in;
        }
        return new FilterInputStream(in) {
            @Override
            public int read() throws IOException {
                int b = super.read();
                if (b >= 0) {
                    onBytes.accept(1);
                }
                return b;
            }

            @Override
            public int read(byte[] buf, int off, int len) throws IOException {
                int n = super.read(buf, off, len);
                if (n > 0) {
                    onBytes.accept(n);
                }
                return n;
            }
        };
    }

    /**
     * Raw byte output channel of a remote command (stdout is a binary stream, not decoded line
     * by line): used for scenarios like {@code docker save} that must stream an image tar to the
     * other end.
     */
    public final class BinaryChannel implements AutoCloseable {

        private final ChannelExec channel;
        private final InputStream stdout;
        private final Thread errReader;

        private BinaryChannel(ChannelExec channel, InputStream stdout, Thread errReader) {
            this.channel = channel;
            this.stdout = stdout;
            this.errReader = errReader;
        }

        /** Raw stdout byte stream of the command (the caller must read it to the end) */
        public InputStream stdout() {
            return stdout;
        }

        /**
         * Waits for the command to end and returns the exit code (call after stdout is drained).
         */
        public int waitFor() throws Exception {
            while (!channel.isClosed()) {
                Thread.sleep(100);
            }
            errReader.join(2000);
            return channel.getExitStatus();
        }

        @Override
        public void close() {
            channel.disconnect();
        }
    }

    /**
     * Opens the binary output channel of a remote command (stdout read as raw bytes).
     */
    public BinaryChannel openBinaryChannel(Session session, String command, LineListener lineListener)
            throws Exception {
        ChannelExec channel = (ChannelExec) session.openChannel("exec");
        channel.setCommand(command);
        channel.setPty(false);
        InputStream stdout = channel.getInputStream();
        InputStream stderr = channel.getErrStream();
        channel.connect(properties.getSshConnectTimeout());
        Thread errReader = daemonReader(stderr, line -> lineListener.accept("[stderr] " + line));
        return new BinaryChannel(channel, stdout, errReader);
    }

    /**
     * Binary pipe execution: source is streamed into the remote stdin while remote stdout/stderr
     * are delivered line by line.
     * <p>
     * When source reaches EOF, JSch sends EOF to the remote stdin and the command finishes;
     * nothing is written to disk in between, suitable for direct image transfer such as
     * {@code docker save | docker load}.
     *
     * @param onConnected callback after channel connect and before output reading; null when the
     *                    caller does not care
     * @return command exit code
     */
    public int pipeInto(Session session, String command, InputStream source, LineListener lineListener,
                        Consumer<Channel> onConnected)
            throws Exception {
        ChannelExec channel = null;
        Thread errReader = null;
        try {
            channel = (ChannelExec) session.openChannel("exec");
            channel.setCommand(command);
            channel.setPty(false);
            // JSch reads from source on its own thread and writes the remote stdin, sending EOF at source EOF
            channel.setInputStream(source);
            InputStream stdout = channel.getInputStream();
            InputStream stderr = channel.getErrStream();
            channel.connect(properties.getSshConnectTimeout());
            if (onConnected != null) {
                onConnected.accept(channel);
            }

            errReader = daemonReader(stderr, line -> lineListener.accept("[stderr] " + line));
            readLines(stdout, lineListener);

            while (!channel.isClosed()) {
                Thread.sleep(100);
            }
            if (errReader != null) {
                errReader.join(2000);
            }
            return channel.getExitStatus();
        } finally {
            if (channel != null) {
                channel.disconnect();
            }
        }
    }

    /**
     * Creates a daemon thread that consumes the stream line by line, preventing a deadlock
     * caused by a full peer buffer.
     */
    private Thread daemonReader(InputStream in, LineListener listener) {
        Thread thread = new Thread(() -> readLines(in, listener));
        thread.setDaemon(true);
        thread.start();
        return thread;
    }

    /**
     * Creates the remote parent directory (mkdir -p when missing).
     */
    private void ensureRemoteDir(Session session, String remotePath) throws Exception {
        int slash = remotePath.lastIndexOf('/');
        if (slash <= 0) {
            throw new IllegalArgumentException("Invalid remote path (must be absolute): " + remotePath);
        }
        String dir = remotePath.substring(0, slash);
        int mkdirExit = execute(session, "mkdir -p " + LocalShell.posixQuote(dir), line -> { });
        if (mkdirExit != 0) {
            throw new IllegalStateException("Failed to create remote directory: " + dir);
        }
    }

    private void readLines(InputStream in, LineListener lineListener) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(in, StandardCharsets.UTF_8))) {
            String line;
            while ((line = reader.readLine()) != null) {
                lineListener.accept(line);
            }
        } catch (IOException e) {
            // Normal interruption when the channel closes; ignore
            log.debug("SSH output stream read ended: {}", e.getMessage());
        }
    }
}
