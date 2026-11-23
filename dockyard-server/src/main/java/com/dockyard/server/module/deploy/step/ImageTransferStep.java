package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.ssh.CredentialCipher;
import com.dockyard.server.ssh.LocalCommandRunner;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshCommandRunner;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.dto.req.PipelineStepDef;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Locale;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Direct image transfer step (type=image_transfer): ships the image from the build machine straight to the
 * target server, without going through a registry
 * <ul>
 *   <li>sftp (default, staged on disk): docker save → build-machine temp file (optionally gzip) → SFTP
 *       download/upload → docker load on the target</li>
 *   <li>stream (streamed, never on disk): docker save's binary output is piped directly into the target's
 *       docker load stdin</li>
 * </ul>
 * Fits intranet / registry-less environments; registry-push scenarios still use the docker_push +
 * compose_deploy (pull) combination
 * <p>
 * The transfer itself is naturally silent in the log (save/gzip/load print no progress), so the size
 * preview, byte progress, and stall detection are all handled by {@link ImageTransferProgress}; the target-side
 * unpack/load after the data is delivered is not part of the byte progress and gets its own preview and
 * finalization timing, so the pipeline never looks stuck at 100%
 */
@Slf4j
@Component
public class ImageTransferStep extends AbstractStepExecutor {

    public ImageTransferStep(CredentialCipher cipher) {
        super(cipher);
    }

    @Override
    public String type() {
        return "image_transfer";
    }

    @Override
    public void execute(StepContext ctx, PipelineStepDef step, TaskLogSink sink) throws Exception {
        StepConfig config = StepConfig.of(step.getConfig());
        String image = resolve(config.strOrNull("imageName"), ctx, "image name");
        StepVariableResolver.validateImageName(image, "image name");
        boolean compress = config.bool("compress", true);
        // When the target is the built-in platform-host record: the image bundle is already in the platform
        // temp dir, no SFTP/SSH needed, import directly on this host
        boolean localTarget = ctx.server() != null && ctx.server().getIsLocal() != null
                && ctx.server().getIsLocal() == 1;
        if (skipIfSameMachine(ctx, sink, image, localTarget)) {
            return;
        }
        if ("stream".equals(config.strOrNull("transport"))) {
            streamTransfer(ctx, sink, image, compress, localTarget);
        } else {
            fileTransfer(ctx, sink, image, compress, localTarget);
        }
    }

    /**
     * No-op detection when the build machine and target server are the same machine: both ends share one docker
     * daemon, so a direct transfer would save the image out, haul it over the network twice through the platform,
     * and load it back onto the same host — paying double network cost and two sets of disk IO (a few hundred MB
     * image takes minutes for nothing)
     * <p>
     * Even when judged the same machine, the image's presence is verified on the target (skip only when inspect
     * succeeds): if the two ends are not actually the same daemon (rootless docker, DOCKER_HOST pointing
     * elsewhere), a missed transfer leaves later steps using a stale image or no image at all — that failure is
     * far harder to trace than waiting a few extra minutes
     *
     * @return true when the transfer was skipped and the caller should end the step immediately
     */
    private boolean skipIfSameMachine(StepContext ctx, TaskLogSink sink, String image, boolean localTarget) {
        DeployServer build = ctx.buildServer();
        DeployServer target = ctx.server();
        boolean sameEndpoint = localTarget ? build == null
                : build != null && target != null && sameMachine(build.getHost(), build.getSshPort(),
                        target.getHost(), target.getSshPort());
        if (!sameEndpoint) {
            return false;
        }
        String where = localTarget ? PLATFORM_LOCATION
                : target.getHost() + ":" + (target.getSshPort() == null ? 22 : target.getSshPort());
        if (!imageExists(ctx.remoteRunner(), image)) {
            sink.append("    Build machine and target server are the same machine (" + where
                    + ") but it does not have the " + image + " image; transferring as usual");
            return false;
        }
        sink.append(">>> Build machine and target server are the same machine (" + where
                + "), the image is already there; skipping the transfer");
        return true;
    }

    /**
     * Whether two machines are the same: compares host + port only (a different SSH user does not change
     * which docker daemon is behind it)
     * <p>
     * Missing host on either side counts as different: better to transfer suspiciously than to misjudge as
     * the same machine and skip the image
     */
    static boolean sameMachine(String hostA, Integer portA, String hostB, Integer portB) {
        String a = hostA == null ? "" : hostA.trim().toLowerCase(Locale.ROOT);
        String b = hostB == null ? "" : hostB.trim().toLowerCase(Locale.ROOT);
        return !a.isEmpty() && !b.isEmpty() && a.equals(b) && portOf(portA) == portOf(portB);
    }

    private static int portOf(Integer port) {
        return port == null || port <= 0 ? 22 : port;
    }

    /** Whether the target already has this image: exit code only — inspect's JSON means nothing to the user and is not echoed */
    private boolean imageExists(CommandRunner runner, String image) {
        try {
            return runner.run("docker image inspect " + image, line -> { }) == 0;
        } catch (Exception e) {
            log.warn("Failed to probe for an existing image on the target: {}", image, e);
            return false;
        }
    }

    /**
     * Pre-transfer size preview: this pipeline prints no progress anywhere, so without this number the user
     * cannot tell how long it will take. Reports the uncompressed size (gzip -1 typically shrinks it to a
     * third or a half); it builds expectations only and never becomes the denominator for percentages. Also
     * points out that with gzip enabled "bytes transferred" counts compressed bytes — otherwise the mismatch
     * between the two numbers gets mistaken for a broken transfer
     */
    private void noteImageSize(StepContext ctx, TaskLogSink sink, String image, boolean compress) {
        // In local Windows cmd mode a single quote is not a quote; pick quoting per the shell semantics of the actual executing side
        String quote = ctx.isRemoteBuild() || !LocalShell.isCmdMode() ? "'" : "\"";
        StringBuilder out = new StringBuilder();
        try {
            int exit = ctx.buildRunner().run("docker image inspect -f " + quote + "{{.Size}}" + quote + " " + image,
                    line -> {
                        if (!line.isBlank()) {
                            out.append(line.trim());
                        }
                    });
            if (exit != 0 || out.length() == 0) {
                return;
            }
            sink.append("    Image is about " + ImageTransferProgress.formatBytes(Long.parseLong(out.toString()))
                    + " (uncompressed; there will be no output during the transfer, progress is reported by bytes sent"
                    + (compress ? ", and bytes sent count gzip-compressed bytes, so they will be smaller than this" : "") + ")");
        } catch (Exception e) {
            // The size is only a hint; failing to fetch it does not affect the transfer
            log.debug("Failed to fetch the image size: {}", image, e);
        }
    }

    /** One-line compression note: clarifies which side compresses and which unpacks, otherwise users assume gzip spares the target machine work */
    private static String compressNote(boolean compress) {
        return compress
                ? "Compression: gzip (gzipped on the save side with gzip -1, gunzipped on the target before docker load)"
                : "Compression: none (the raw tar from docker save goes straight into docker load)";
    }

    /**
     * Hint printed when unpack/import begins: data delivered only means the sender finished — the image still
     * has to be unpacked layer by layer into /var/lib/docker; that stretch is neither in the byte progress nor
     * produces any output, making it the longest silent window of the whole pipeline
     */
    private static String unpackHint(boolean compress) {
        return "Target side " + (compress ? "unpacking and importing (gunzip piped into docker load)" : "importing (docker load)")
                + ": all data has arrived; this step only writes the target's disk and typically takes about as long as the transfer itself";
    }

    /**
     * Imports on the target with timing: in staged mode this stretch is invisible in command output, and
     * without a finalization line it cannot be attributed separately from the upload time (was the network
     * slow, or the target's disk?)
     */
    private void loadOnTarget(StepContext ctx, TaskLogSink sink, String loadCommand, boolean compress)
            throws Exception {
        sink.append("    " + unpackHint(compress));
        long startedAt = System.currentTimeMillis();
        runRemote(ctx, sink, loadCommand, null);
        sink.append(">>> Target-side " + (compress ? "unpack/import" : "import") + " finished in "
                + ImageTransferProgress.duration(System.currentTimeMillis() - startedAt));
    }

    /**
     * Readable message thrown after an SFTP leg is judged stalled: stall detection unblocks by dropping the
     * session, so what surfaces is a raw JSch "session is closed by application"-style exception that leaves
     * users unable to tell a truly dead link from our own session teardown
     *
     * @param leg the leg that stalled (fetch/upload); the direction pinpoints whether it was build-machine-to-platform
     *            or platform-to-target
     *            <p>
     *            package-visible so unit tests can assert the exact wording
     */
    static IllegalStateException stalledLeg(ImageTransferProgress progress, String leg) {
        return new IllegalStateException("The image transfer on the " + leg + " leg was aborted: no bytes passed for "
                + (ImageTransferProgress.STALL_LIMIT_MS / 1000) + " consecutive seconds ("
                + ImageTransferProgress.formatBytes(progress.transferred()) + " sent so far); the link is judged dead and "
                + "the SSH session has been closed; check the network between the platform and the peer, whether the "
                + "peer's disk is full, and whether sshd is still responding");
    }

    /**
     * Staged transfer: build machine produces the image bundle → SFTP to the target → docker load → clean up temp files
     */
    private void fileTransfer(StepContext ctx, TaskLogSink sink, String image, boolean compress,
                              boolean localTarget) throws Exception {
        String name = "dockyard-image-" + ctx.task().getId() + "-" + System.currentTimeMillis()
                + (compress ? ".tar.gz" : ".tar");
        String saveCommand = "docker save " + image + (compress ? " | gzip -1" : "");
        String targetPath = "/tmp/" + name;

        sink.append(">>> Direct image transfer (staged via SFTP): " + image + " → " + ctx.server().getName());
        sink.append("    Source: " + ctx.buildLocation() + ", " + compressNote(compress));
        noteImageSize(ctx, sink, image, compress);

        Integer stepNo = sink.currentStepNo();
        SshExecutor.LineListener echo = line -> sink.append(line, stepNo);
        File localFile = new File(System.getProperty("java.io.tmpdir"), name);
        SshCommandRunner buildSsh = ctx.buildServer() == null ? null : asSshRunner(ctx.buildRunner(), "build machine");
        String buildRemotePath = null;
        long saveStartedAt = System.currentTimeMillis();
        try {
            if (buildSsh == null) {
                // Built on the platform host: docker save writes directly to a local temp file (bytes pass through
                // the platform, so progress can be reported)
                LocalCommandRunner local = asLocalRunner(ctx.buildRunner());
                Process process = local.startBinary(saveCommand, echo);
                // No EOF hint here: in staged mode the bytes flow into a local temp file, not the target; EOF only
                // means the bundle finished writing, and the real unpack/import is announced right below in loadOnTarget
                try (ImageTransferProgress progress = startProgress(sink, stepNo, process::destroyForcibly)) {
                    try (InputStream in = progress.wrap(process.getInputStream())) {
                        Files.copy(in, localFile.toPath(), StandardCopyOption.REPLACE_EXISTING);
                    }
                    int exit = process.waitFor();
                    if (exit != 0) {
                        throw new IllegalStateException("docker save execution failed (exit code " + exit + "): " + image);
                    }
                }
            } else {
                // Built on a remote build machine: generate the remote bundle first, then download it to the platform for staging
                buildRemotePath = "/tmp/" + name;
                sink.append("    (Image bundle being generated on the build machine; no output meanwhile)");
                runBuild(ctx, sink, saveCommand + " > " + buildRemotePath, null);
                // The fetch back also starts at hundreds of MB: wire the SFTP byte callbacks into the heartbeat
                // so the log has evidence the transfer is still alive
                sink.append("    Fetching to the platform for staging (SFTP download, progress reported by bytes received)");
                try (ImageTransferProgress progress = startProgress(sink, stepNo, buildSsh::abort)) {
                    try {
                        buildSsh.downloadFile(buildRemotePath, localFile, progress::countBytes);
                    } catch (Exception e) {
                        if (progress.stalled()) {
                            throw stalledLeg(progress, "fetch");
                        }
                        throw e;
                    }
                }
            }
            sink.append(">>> Image bundle ready: " + ImageTransferProgress.formatBytes(localFile.length())
                    + ", produced in " + ImageTransferProgress.duration(System.currentTimeMillis() - saveStartedAt));
            if (localTarget) {
                // Target = platform host: the bundle is already in the platform temp dir, no upload needed, import locally (path normalized to forward slashes for bash)
                String localPath = localFile.getAbsolutePath().replace("\\", "/");
                String loadCommand = compress
                        ? "gzip -dc '" + localPath + "' | docker load"
                        : "docker load -i '" + localPath + "'";
                loadOnTarget(ctx, sink, loadCommand, compress);
            } else {
                SshCommandRunner targetSsh = asSshRunner(ctx.remoteRunner(), "target server");
                // Without saying something first, the gap from here to "uploaded" would be one long blank; once the
                // callbacks are wired in, the heartbeat reports bytes all the way
                sink.append("    Uploading (SFTP upload to the target server, progress reported by bytes sent)");
                try (ImageTransferProgress progress = startProgress(sink, stepNo, targetSsh::abort)) {
                    try {
                        targetSsh.uploadLocalFile(targetPath, localFile, progress::countBytes);
                    } catch (Exception e) {
                        if (progress.stalled()) {
                            throw stalledLeg(progress, "upload");
                        }
                        throw e;
                    }
                    sink.append(">>> Uploaded to the target server: " + targetPath + ", " + progress.summary());
                }

                String loadCommand = compress
                        ? "gzip -dc " + targetPath + " | docker load"
                        : "docker load -i " + targetPath;
                loadOnTarget(ctx, sink, loadCommand, compress);
                runRemote(ctx, sink, "rm -f " + targetPath, "rm -f " + targetPath);
            }
            runRemote(ctx, sink, "docker image inspect " + image + " > /dev/null",
                    "docker image inspect " + image);
        } finally {
            deleteQuietly(localFile, sink);
            if (buildRemotePath != null) {
                deleteRemoteQuietly(buildSsh, buildRemotePath, sink);
            }
        }
    }

    /**
     * Streamed transfer: docker save's binary output is piped over SSH into the target's docker load, never
     * touching disk
     */
    private void streamTransfer(StepContext ctx, TaskLogSink sink, String image, boolean compress,
                                boolean localTarget) throws Exception {
        String saveCommand = "docker save " + image + (compress ? " | gzip -1" : "");
        String loadCommand = compress ? "gzip -dc | docker load" : "docker load";

        sink.append(">>> Direct image transfer (streamed, never on disk): " + image + " → "
                + (localTarget ? "the platform host" : ctx.server().getName()));
        sink.append("    Source: " + ctx.buildLocation() + ", " + compressNote(compress));
        noteImageSize(ctx, sink, image, compress);

        Integer stepNo = sink.currentStepNo();
        Thread worker = Thread.currentThread();
        // Default cancel action: drop the target's execution channel (the pumping thread is blocked writing
        // into it); branches involving local processes / the remote save channel append their own handles below
        CommandRunner targetRunner = localTarget ? ctx.localRunner() : ctx.remoteRunner();
        AtomicReference<Runnable> cancel = new AtomicReference<>(() -> targetRunner.abort(worker));
        // Once the data is delivered (source EOF) the target-side unpack/import begins; that stretch is not in
        // the byte progress, so EOF is the exact moment to print one hint
        try (ImageTransferProgress progress = startProgress(sink, stepNo, () -> cancel.get().run(),
                () -> sink.append("    " + unpackHint(compress), stepNo))) {
            try {
                pumpStream(ctx, sink, stepNo, progress, cancel, image, saveCommand, loadCommand, localTarget);
            } catch (Exception e) {
                if (progress.stalled()) {
                    throw new IllegalStateException("Direct image transfer aborted: no data passed for "
                            + (ImageTransferProgress.STALL_LIMIT_MS / 1000) + " consecutive seconds ("
                            + ctx.buildLocation() + " → " + (localTarget ? "the platform host" : targetLocation(ctx))
                            + "); the execution channel has been closed. Check the network between the two machines and "
                            + "whether the target's docker load is still writing to disk (image import needs enough space "
                            + "on the disk hosting /var/lib/docker)");
                }
                throw e;
            }
            sink.append(">>> Direct transfer finished: " + progress.summary());
        }
        runRemote(ctx, sink, "docker image inspect " + image + " > /dev/null",
                "docker image inspect " + image);
    }

    /**
     * Pumps data for all four "save side × load side" combinations: every data flow is counted and reported
     * through progress
     */
    private void pumpStream(StepContext ctx, TaskLogSink sink, Integer stepNo, ImageTransferProgress progress,
                            AtomicReference<Runnable> cancel, String image, String saveCommand, String loadCommand,
                            boolean localTarget) throws Exception {
        // Output lines come from SSH/child-process reader threads; carry the step number explicitly or ownership is lost
        SshExecutor.LineListener echo = line -> sink.append(line, stepNo);
        if (localTarget) {
            // Target = platform host: docker load runs on the platform host itself, and the save side's output is
            // written straight into the load process's stdin
            Process loadProcess = new LocalCommandRunner().startBinary(loadCommand, echo);
            andCancel(cancel, loadProcess::destroyForcibly);
            try {
                if (ctx.buildServer() != null) {
                    SshCommandRunner buildSsh = asSshRunner(ctx.buildRunner(), "build machine");
                    try (SshExecutor.BinaryChannel source = buildSsh.openBinaryChannel(saveCommand, echo)) {
                        progress.wrap(source.stdout()).transferTo(loadProcess.getOutputStream());
                        loadProcess.getOutputStream().close();
                        int saveExit = source.waitFor();
                        int loadExit = loadProcess.waitFor();
                        checkExits(saveExit, loadExit, image);
                    }
                } else {
                    Process saveProcess = asLocalRunner(ctx.buildRunner()).startBinary(saveCommand, echo);
                    andCancel(cancel, saveProcess::destroyForcibly);
                    progress.wrap(saveProcess.getInputStream()).transferTo(loadProcess.getOutputStream());
                    loadProcess.getOutputStream().close();
                    int saveExit = saveProcess.waitFor();
                    int loadExit;
                    try {
                        loadExit = loadProcess.waitFor();
                    } catch (Exception e) {
                        saveProcess.destroyForcibly();
                        loadProcess.destroyForcibly();
                        throw e;
                    }
                    checkExits(saveExit, loadExit, image);
                }
            } finally {
                // On the normal path the process has already exited; this only catches the abnormal path so no orphan survives
                loadProcess.destroyForcibly();
            }
            return;
        }

        SshCommandRunner targetSsh = asSshRunner(ctx.remoteRunner(), "target server");
        if (ctx.buildServer() != null) {
            SshCommandRunner buildSsh = asSshRunner(ctx.buildRunner(), "build machine");
            try (SshExecutor.BinaryChannel source = buildSsh.openBinaryChannel(saveCommand, echo)) {
                int loadExit = targetSsh.pipeInto(loadCommand, progress.wrap(source.stdout()), echo);
                int saveExit = source.waitFor();
                checkExits(saveExit, loadExit, image);
            }
        } else {
            LocalCommandRunner local = asLocalRunner(ctx.buildRunner());
            Process process = local.startBinary(saveCommand, echo);
            andCancel(cancel, process::destroyForcibly);
            int loadExit;
            int saveExit;
            try {
                loadExit = targetSsh.pipeInto(loadCommand, progress.wrap(process.getInputStream()), echo);
                saveExit = process.waitFor();
            } catch (Exception e) {
                process.destroyForcibly();
                throw e;
            }
            checkExits(saveExit, loadExit, image);
        }
    }

    /** Creates and starts a transfer heartbeat (progress reporting plus stall detection) */
    private ImageTransferProgress startProgress(TaskLogSink sink, Integer stepNo, Runnable onCancel) {
        return startProgress(sink, stepNo, onCancel, null);
    }

    /** Same as above, with an extra hint when the source hits EOF (sender finished); null means no hint */
    private ImageTransferProgress startProgress(TaskLogSink sink, Integer stepNo, Runnable onCancel,
                                                Runnable onSourceSent) {
        ImageTransferProgress progress = new ImageTransferProgress(sink, stepNo, onCancel, onSourceSent);
        progress.start();
        return progress;
    }

    /** Appends an extra cancel action: stall detection must also kill related local processes — dropping the channel alone cannot kill local child processes */
    private static void andCancel(AtomicReference<Runnable> cancel, Runnable extra) {
        Runnable previous = cancel.get();
        cancel.set(() -> {
            previous.run();
            extra.run();
        });
    }

    /**
     * Validates both ends' exit codes: a save-side failure usually makes the load side read truncated data, so
     * the save failure is reported first
     */
    private void checkExits(int saveExit, int loadExit, String image) {
        if (saveExit != 0) {
            throw new IllegalStateException("docker save execution failed (exit code " + saveExit + "): " + image);
        }
        if (loadExit != 0) {
            throw new IllegalStateException("docker load execution failed (exit code " + loadExit + "): " + image);
        }
    }

    private SshCommandRunner asSshRunner(CommandRunner runner, String label) {
        if (runner instanceof SshCommandRunner ssh) {
            return ssh;
        }
        throw new IllegalStateException(label + " is not connected over SSH; cannot transfer the image directly");
    }

    private LocalCommandRunner asLocalRunner(CommandRunner runner) {
        if (runner instanceof LocalCommandRunner local) {
            return local;
        }
        throw new IllegalStateException("The platform-host execution channel is unavailable; cannot run docker save");
    }

    private void deleteQuietly(File file, TaskLogSink sink) {
        try {
            if (file.exists() && Files.deleteIfExists(file.toPath())) {
                sink.append(">>> Cleaned up the local temp image bundle: " + file.getAbsolutePath());
            }
        } catch (Exception e) {
            log.warn("Failed to clean up the local temp image bundle: {}", file.getAbsolutePath(), e);
        }
    }

    private void deleteRemoteQuietly(SshCommandRunner runner, String remotePath, TaskLogSink sink) {
        try {
            int exit = runner.run("rm -f " + remotePath, line -> { });
            if (exit == 0) {
                sink.append(">>> Cleaned up the build machine's temp image bundle: " + remotePath);
            }
        } catch (Exception e) {
            log.warn("Failed to clean up the build machine's temp image bundle: {}", remotePath, e);
        }
    }
}
