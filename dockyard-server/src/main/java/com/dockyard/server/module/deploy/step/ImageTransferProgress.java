package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import lombok.extern.slf4j.Slf4j;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Byte counting, heartbeat progress and dead-link detection for direct image transfer.
 * <p>
 * Nothing on the direct-transfer pipeline reports progress: {@code docker save} writes the tar straight
 * to stdout, {@code gzip -1} stays silent, and {@code docker load} prints a single "Loaded image:" line
 * only at the end, while bytes are pumped by the SSH library's internal threads — the Java side originally
 * had zero counting points. A few-hundred-MB transfer therefore shows as minutes of blank task log, with
 * no way to tell "still transferring" from "hung" (running tasks are exempt from the watchdog, so a truly
 * hung one never terminates itself).
 * <p>
 * This class wraps the data stream to add byte counting, with an independent heartbeat reporting progress
 * at fixed intervals; the heartbeat also owns dead-link detection — the counter only updates when new bytes
 * pass, so "no bytes at all" can only be discovered by a side timer, never by the data thread itself
 */
@Slf4j
final class ImageTransferProgress implements AutoCloseable {

    /** Heartbeat period (ms); also the minimum interval between adjacent progress lines */
    static final long TICK_MS = 5_000L;

    /** Zero-progress limit (ms): the link is declared dead when no byte passes for this long */
    static final long STALL_LIMIT_MS = 180_000L;

    private static final String[] UNITS = {"KB", "MB", "GB", "TB"};

    private final TaskLogSink sink;
    private final Integer stepNo;
    /** Cancel action after a dead link is declared (closes the execution channel), provided by the caller */
    private final Runnable onCancel;
    /** Extra hint once the source hits EOF: the sender finishing its data does not end the transfer, the target still needs time to decompress and import; null means no hint */
    private final Runnable onSourceSent;
    private final long startedAt = System.currentTimeMillis();

    private final AtomicLong transferred = new AtomicLong();
    private final AtomicLong lastByteAt = new AtomicLong(startedAt);
    /** When the data source hit EOF: target-side decompress+import time counts only from this moment */
    private final AtomicLong sentAt = new AtomicLong();
    private final AtomicBoolean sent = new AtomicBoolean();

    /** Time and byte count of the last report: touched only by the heartbeat thread */
    private long reportedAt = startedAt;
    private long reportedBytes;
    private volatile boolean stalled;
    private ScheduledExecutorService heartbeat;

    ImageTransferProgress(TaskLogSink sink, Integer stepNo, Runnable onCancel) {
        this(sink, stepNo, onCancel, null);
    }

    ImageTransferProgress(TaskLogSink sink, Integer stepNo, Runnable onCancel, Runnable onSourceSent) {
        this.sink = sink;
        this.stepNo = stepNo;
        this.onCancel = onCancel;
        this.onSourceSent = onSourceSent;
    }

    /** Starts the heartbeat thread (daemon; reclaimed when the instance is closed) */
    void start() {
        heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "image-transfer-progress");
            thread.setDaemon(true);
            return thread;
        });
        heartbeat.scheduleWithFixedDelay(this::tickSafely, TICK_MS, TICK_MS, TimeUnit.MILLISECONDS);
    }

    /**
     * Wraps the data source: the hot path only adds to the counter and refreshes the "last byte" timestamp,
     * formatting is left to the heartbeat thread so the 32KB-at-a-time data pump is never slowed by
     * string concatenation
     */
    InputStream wrap(InputStream source) {
        return new FilterInputStream(source) {
            @Override
            public int read() throws IOException {
                int b = super.read();
                if (b >= 0) {
                    markBytes(1);
                } else {
                    markSent();
                }
                return b;
            }

            @Override
            public int read(byte[] buf, int off, int len) throws IOException {
                int n = super.read(buf, off, len);
                if (n > 0) {
                    markBytes(n);
                } else if (n < 0) {
                    markSent();
                }
                return n;
            }
        };
    }

    /**
     * Emits a hint on first EOF: from here on the counter stops growing while the target's decompress+import
     * is only half done — without this line the link looks stuck at the final 100%
     * <p>
     * Triggered by the data-pump thread (JSch's reader / the local subprocess reader); exceptions must never
     * be thrown back into the data path
     */
    private void markSent() {
        if (onSourceSent == null || !sent.compareAndSet(false, true)) {
            return;
        }
        sentAt.set(System.currentTimeMillis());
        try {
            onSourceSent.run();
        } catch (Exception e) {
            log.debug("Failed to write the source-sent hint: {}", e.getMessage());
        }
    }

    private void markBytes(long count) {
        transferred.addAndGet(count);
        lastByteAt.set(System.currentTimeMillis());
    }

    /**
     * Counts traffic for links (SFTP) that stay outside the stream and only callback "this chunk is N bytes":
     * must stay in the same accounting as {@link #wrap}, or the heartbeat would declare a live transfer dead
     * and the byte total would miss the entire relay segment
     */
    void countBytes(long count) {
        markBytes(count);
    }

    /** A single exception must never escape the periodic task: scheduleWithFixedDelay cancels all future runs permanently on the first throw */
    private void tickSafely() {
        try {
            tick(System.currentTimeMillis());
        } catch (Exception e) {
            log.warn("Image-transfer progress heartbeat failed stepNo={}", stepNo, e);
        }
    }

    /**
     * Runs one heartbeat: reports progress per interval when new bytes arrived, declares a dead link and
     * cancels once the zero-progress limit is exceeded
     * <p>
     * Package-visible so unit tests can drive the clock directly, bypassing the thread
     */
    void tick(long now) {
        long bytes = transferred.get();
        if (bytes > reportedBytes && now - reportedAt >= TICK_MS) {
            append(">>> Transferring (elapsed " + duration(now - startedAt) + "): " + formatBytes(bytes)
                    + " transferred, avg " + rate(bytes, now - startedAt));
            reportedBytes = bytes;
            reportedAt = now;
        }
        if (!stalled && now - lastByteAt.get() >= STALL_LIMIT_MS) {
            stalled = true;
            append(">>> Transfer stalled: no data passed for " + (STALL_LIMIT_MS / 1000)
                    + " seconds (total transferred " + formatBytes(bytes)
                    + "); the link is declared dead and the execution channel is being closed");
            onCancel.run();
        }
    }

    /** Final summary (for the step's "transfer complete" line): total + elapsed + avg rate */
    String summary() {
        long now = System.currentTimeMillis();
        long millis = Math.max(1L, now - startedAt);
        long bytes = transferred.get();
        String base = formatBytes(bytes) + ", took " + duration(millis) + " (avg " + rate(bytes, millis) + ")";
        long handoverAt = sentAt.get();
        // Everything after the data handover is spent on target-side decompress+import, invisible to byte
        // progress; reported separately in the summary
        return handoverAt == 0L ? base
                : base + ", of which target-side decompress+import took " + duration(now - handoverAt);
    }

    /** Whether a dead link was declared: the transfer thread throws on channel close right after, and the caller swaps in a readable message */
    boolean stalled() {
        return stalled;
    }

    /** Total bytes that have passed through */
    long transferred() {
        return transferred.get();
    }

    /** When the last new byte passed: the dead-link baseline (the heartbeat measures only local time, avoiding clock skew between the two ends) */
    long lastByteAt() {
        return lastByteAt.get();
    }

    /** When the sender handed over all data (source EOF); 0 means not yet */
    long sentAt() {
        return sentAt.get();
    }

    private void append(String content) {
        sink.append(content, stepNo);
    }

    @Override
    public void close() {
        if (heartbeat != null) {
            heartbeat.shutdownNow();
            heartbeat = null;
        }
    }

    /** Human-readable bytes: base 1024, consistent with capacity conventions (B/KB/MB/GB/TB, one decimal) */
    static String formatBytes(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        double value = bytes;
        int idx = -1;
        while (value >= 1024 && idx < UNITS.length - 1) {
            value /= 1024;
            idx++;
        }
        return String.format(Locale.ROOT, "%.1f %s", value, UNITS[idx]);
    }

    /** Average rate (e.g. "12.4 MB/s"); a placeholder is returned when elapsed is unknown or non-positive, never an astronomical divide-by-zero number */
    static String rate(long bytes, long millis) {
        if (millis <= 0) {
            return "-";
        }
        return formatBytes((long) (bytes * 1000.0 / millis)) + "/s";
    }

    /** Human-readable duration: seconds only under 60, minutes+seconds above */
    static String duration(long millis) {
        long sec = millis / 1000;
        return sec < 60 ? sec + "s" : (sec / 60) + "m" + String.format(Locale.ROOT, "%02ds", sec % 60);
    }
}
