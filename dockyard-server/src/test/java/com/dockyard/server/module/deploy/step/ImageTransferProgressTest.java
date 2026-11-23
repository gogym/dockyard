package com.dockyard.server.module.deploy.step;

import com.dockyard.server.module.deploy.engine.TaskLogSink;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Image direct-transfer progress tests: byte counting, heartbeat cadence, dead-link detection,
 * capacity/rate formatting
 * <p>
 * tick is driven directly by the test with explicit timestamps, bypassing threads to avoid timing jitter
 */
class ImageTransferProgressTest {

    private final TaskLogSink sink = mock(TaskLogSink.class);

    private ImageTransferProgress progress(Integer stepNo, Runnable onCancel) {
        return new ImageTransferProgress(sink, stepNo, onCancel);
    }

    private ImageTransferProgress progress(Integer stepNo, Runnable onCancel, Runnable onSourceSent) {
        return new ImageTransferProgress(sink, stepNo, onCancel, onSourceSent);
    }

    private void drain(InputStream in) throws IOException {
        while (in.read() >= 0) {
            // Read byte by byte, also covering the single-byte read counting branch
        }
    }

    @Test
    void wrapShouldCountEveryByteThrough() throws Exception {
        try (ImageTransferProgress p = progress(4, () -> { })) {
            byte[] payload = new byte[4096];

            drain(p.wrap(new ByteArrayInputStream(payload)));

            assertEquals(4096, p.transferred());
        }
    }

    @Test
    void wrapShouldNotCountEof() throws Exception {
        try (ImageTransferProgress p = progress(4, () -> { })) {
            byte[] buf = new byte[16];

            int n = p.wrap(new ByteArrayInputStream(new byte[5])).read(buf, 0, buf.length);
            int eof = p.wrap(new ByteArrayInputStream(new byte[0])).read(buf, 0, buf.length);

            assertEquals(5, n);
            assertEquals(-1, eof);
            assertEquals(5, p.transferred(), "EOF must not be counted as a byte");
        }
    }

    @Test
    void tickShouldReportProgressWithStepNo() throws Exception {
        AtomicInteger cancelled = new AtomicInteger();
        try (ImageTransferProgress p = progress(7, cancelled::incrementAndGet)) {
            drain(p.wrap(new ByteArrayInputStream(new byte[2048])));

            // The timestamp is anchored to the in-stream baseline: using the now cached before construction differs by a few milliseconds and would not report
            p.tick(p.lastByteAt() + ImageTransferProgress.TICK_MS);

            verify(sink).append(argThat(line ->
                    line.startsWith(">>> Transferring") && line.contains("2.0 KB transferred")), eq(7));
            assertEquals(0, cancelled.get(), "bytes flowing through must not trigger the dead-link verdict");
        }
    }

    @Test
    void tickShouldStaySilentWithoutNewBytes() throws Exception {
        try (ImageTransferProgress p = progress(7, () -> { })) {
            drain(p.wrap(new ByteArrayInputStream(new byte[2048])));
            long reportAt = p.lastByteAt() + ImageTransferProgress.TICK_MS;
            p.tick(reportAt);

            // The second tick has neither new bytes nor the zero-progress limit reached: nothing may be reported, otherwise the log floods with empty "0 B/s" lines
            p.tick(reportAt + ImageTransferProgress.TICK_MS);

            verify(sink, times(1)).append(any(), eq(7));
        }
    }

    @Test
    void tickShouldCancelOnceWhenNoByteFlows() throws Exception {
        AtomicInteger cancelled = new AtomicInteger();
        try (ImageTransferProgress p = progress(2, cancelled::incrementAndGet)) {
            drain(p.wrap(new ByteArrayInputStream(new byte[1024])));
            long stuck = p.lastByteAt() + ImageTransferProgress.STALL_LIMIT_MS;

            p.tick(stuck);
            p.tick(stuck + ImageTransferProgress.TICK_MS);

            assertEquals(1, cancelled.get(), "the dead link triggers cancel once; repeated triggers would keep tearing down the channel");
            verify(sink).append(argThat(line ->
                    line.startsWith(">>> Transfer stalled") && line.contains("total transferred 1.0 KB")), eq(2));
            assertTrue(p.stalled());
        }
    }

    @Test
    void tickShouldNotJudgeStallBeforeLimit() throws Exception {
        AtomicInteger cancelled = new AtomicInteger();
        try (ImageTransferProgress p = progress(2, cancelled::incrementAndGet)) {
            drain(p.wrap(new ByteArrayInputStream(new byte[1024])));

            // A normal pause under backpressure (1s short of the limit) must not kill: slow target disks during large-image import are the norm
            p.tick(p.lastByteAt() + ImageTransferProgress.STALL_LIMIT_MS - 1000);

            assertEquals(0, cancelled.get());
            assertFalse(p.stalled());
        }
    }

    @Test
    void formatBytesShouldUse1024Units() {
        assertEquals("0 B", ImageTransferProgress.formatBytes(0));
        assertEquals("512 B", ImageTransferProgress.formatBytes(512));
        assertEquals("1.0 KB", ImageTransferProgress.formatBytes(1024));
        assertEquals("12.4 MB", ImageTransferProgress.formatBytes(13_002_342));
        assertEquals("1.4 GB", ImageTransferProgress.formatBytes(1_503_238_552L));
    }

    @Test
    void rateShouldAvoidDivideByZero() {
        assertEquals("-", ImageTransferProgress.rate(1024, 0));
        assertEquals("1.0 KB/s", ImageTransferProgress.rate(1024, 1000));
        assertEquals("0 B/s", ImageTransferProgress.rate(0, 5000));
    }

    @Test
    void durationShouldSwitchToMinutesOverOneMinute() {
        assertEquals("41s", ImageTransferProgress.duration(41_000));
        assertEquals("2m05s", ImageTransferProgress.duration(125_000));
        assertEquals("0s", ImageTransferProgress.duration(999));
    }

    @Test
    void summaryShouldGiveTotalElapsedAndRate() throws Exception {
        try (ImageTransferProgress p = progress(1, () -> { })) {
            drain(p.wrap(new ByteArrayInputStream(new byte[4096])));

            String summary = p.summary();

            assertTrue(summary.startsWith("4.0 KB, took "), summary);
            assertTrue(summary.contains("avg "), summary);
        }
    }

    @Test
    void neverStartedProgressShouldCloseIdempotently() {
        ImageTransferProgress p = progress(1, () -> { });

        p.close();
        p.close();

        assertEquals(0, p.transferred());
    }

    /**
     * The source-handover hint fires exactly once: EOF can be read repeatedly (after transferTo there are
     * still stream-close paths), and an exception thrown by the hint itself must never flow back into the
     * data thread — that would end the whole direct transfer as a "log exception"
     */
    @Test
    void sourceEofShouldNotifyExactlyOnceAndNotBreakDataReader() throws Exception {
        AtomicInteger notified = new AtomicInteger();
        try (ImageTransferProgress p = progress(3, () -> { }, () -> {
            notified.incrementAndGet();
            throw new IllegalStateException("log write failed");
        })) {
            InputStream wrapped = p.wrap(new ByteArrayInputStream(new byte[8]));

            while (wrapped.read() >= 0) {
                // Read until EOF
            }
            wrapped.read();

            assertEquals(1, notified.get(), "the handover hint fires exactly once");
            assertTrue(p.sentAt() > 0L, "the handover time should be recorded");
            assertEquals(8, p.transferred());
        }
    }

    /** The summary must break out the target-side decompress+import segment separately: it is invisible to byte progress and would never show without this line */
    @Test
    void summaryShouldBreakOutTargetUnpackTime() throws Exception {
        try (ImageTransferProgress p = progress(1, () -> { })) {
            drain(p.wrap(new ByteArrayInputStream(new byte[4096])));
            // After handover the target machine stays busy for 65s: this segment is fully invisible to byte counting
            ReflectionTestUtils.setField(p, "sentAt", new AtomicLong(System.currentTimeMillis() - 65_000));

            assertTrue(p.summary().contains(", of which target-side decompress+import took 1m05s"), p.summary());
        }
    }

    /** Without handover (sentAt still 0) the summary must not claim a decompress+import duration: a 0 baseline would compute an astronomical number */
    @Test
    void summaryWithoutHandoverShouldNotClaimUnpackTime() throws Exception {
        try (ImageTransferProgress p = progress(1, () -> { })) {
            drain(p.wrap(new ByteArrayInputStream(new byte[4096])));

            assertFalse(p.summary().contains("decompress+import"), p.summary());
        }
    }

    /**
     * Bytes of the SFTP relay segment arrive via callback (not through the stream) and must share the same
     * counter as wrap: otherwise the heartbeat would judge a transfer with active traffic as a dead link,
     * and the byte total would miss the entire relay segment
     */
    @Test
    void countBytesShouldFeedTheSameCounterAsWrap() throws Exception {
        AtomicInteger cancelled = new AtomicInteger();
        try (ImageTransferProgress p = progress(6, cancelled::incrementAndGet)) {
            p.countBytes(1024);
            p.tick(p.lastByteAt() + ImageTransferProgress.TICK_MS);

            assertEquals(1024, p.transferred());
            verify(sink).append(argThat(line -> line.startsWith(">>> Transferring")
                    && line.contains("1.0 KB transferred")), eq(6));

            // Slow but bytes keep flowing: 1s short of the zero-progress limit must not kill
            p.countBytes(1024);
            p.tick(p.lastByteAt() + ImageTransferProgress.STALL_LIMIT_MS - 1000);

            assertEquals(2048, p.transferred());
            assertEquals(0, cancelled.get());
            assertFalse(p.stalled());
        }
    }
}
