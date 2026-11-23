package com.dockyard.server.ssh;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.util.concurrent.atomic.AtomicLong;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertSame;

/**
 * SFTP download direction byte-counting wrapper tests: progress reporting for image transfer
 * between the build machine and the platform relies entirely on it.
 * <p>
 * The consequence of undercounting is not "half a log line missing" — the heartbeat would classify
 * a transfer that still has bytes flowing both ways as a dead link and tear down the session.
 */
class SshExecutorSftpCountingTest {

    @Test
    void noListenerMeansTheStreamIsPassedThroughUntouched() {
        InputStream in = new ByteArrayInputStream(new byte[32]);

        assertSame(in, SshExecutor.counting(in, null), "must not wrap the stream when counting is disabled");
    }

    @Test
    void blockReadsShouldBeCountedAsTheyAreTaken() throws Exception {
        AtomicLong bytes = new AtomicLong();
        byte[] buf = new byte[8];

        try (InputStream in = SshExecutor.counting(new ByteArrayInputStream(new byte[30]), bytes::addAndGet)) {
            while (in.read(buf, 0, buf.length) > 0) {
                // Block reads, matching how Files.copy consumes the stream
            }
            // EOF must not be counted: counting it would report more bytes transferred than the image actually has
            in.read(buf, 0, buf.length);
        }

        assertEquals(30, bytes.get());
    }

    /** Single-byte reads must be counted too: FilterInputStream's single-byte read bypasses the
     * block-read entry point, so overriding only that one silently undercounts. */
    @Test
    void singleByteReadsShouldBeCountedToo() throws Exception {
        AtomicLong bytes = new AtomicLong();

        try (InputStream in = SshExecutor.counting(new ByteArrayInputStream(new byte[5]), bytes::addAndGet)) {
            while (in.read() >= 0) {
                // Read byte by byte until exhausted
            }
        }

        assertEquals(5, bytes.get());
    }
}
