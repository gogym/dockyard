package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import com.dockyard.server.domain.entity.DeployTaskLog;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

/**
 * Task-log sink tests (repository and SSE service mocked)
 * <p>
 * The idle-period fallback flush thread is started by the deploy task engine; these tests never touch the
 * thread and call {@code flushIdleBuffers()} directly to verify the logic
 */
class TaskLogSinkTest {

    private DeployTaskLogRepository taskLogRepository;
    private LogStreamService logStreamService;
    private TaskLogSink sink;

    @BeforeEach
    void setUp() {
        taskLogRepository = mock(DeployTaskLogRepository.class);
        logStreamService = mock(LogStreamService.class);
        sink = new TaskLogSink(1001L, taskLogRepository, logStreamService);
    }

    @AfterEach
    void tearDown() {
        // The sink registers itself in a static table (scanned by the fallback thread); close it after each test so the periodic scan of other tests is unaffected
        sink.close();
    }

    @Test
    void appendShouldAssignSequentialLineNoAndBroadcast() {
        sink.append("line-1");
        sink.append("line-2");
        sink.append("");

        assertEquals(3, sink.currentLineNo(), "empty lines take line numbers too, keeping log numbering consistent with the terminal");

        ArgumentCaptor<DeployTaskLog> captor = ArgumentCaptor.forClass(DeployTaskLog.class);
        verify(logStreamService, times(3)).broadcast(captor.capture());
        List<DeployTaskLog> broadcasted = captor.getAllValues();
        assertEquals(1, broadcasted.get(0).getLineNo());
        assertEquals(2, broadcasted.get(1).getLineNo());
        assertEquals(3, broadcasted.get(2).getLineNo());
        assertEquals(1001L, broadcasted.get(0).getTaskId());
        assertEquals("line-1", broadcasted.get(0).getContent());
    }

    @Test
    void flushWhenBufferReachesBatchSize() {
        for (int i = 1; i <= 50; i++) {
            sink.append("line-" + i);
        }

        // 50 lines trigger one batched insert instead of 50 single-row inserts
        ArgumentCaptor<List<DeployTaskLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(taskLogRepository, times(1)).insert(captor.capture());
        assertEquals(50, captor.getValue().size());
        assertEquals(50, captor.getValue().get(49).getLineNo());
    }

    @Test
    void closeShouldFlushRemainingBuffer() {
        sink.append("only-line");
        // Below the batch threshold, not persisted yet
        verify(taskLogRepository, never()).insert(anyList());

        sink.close();
        ArgumentCaptor<List<DeployTaskLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(taskLogRepository, times(1)).insert(captor.capture());
        assertEquals("only-line", captor.getValue().get(0).getContent());
    }

    @Test
    void oversizeLineShouldBeTruncated() {
        sink.append("x".repeat(5000));
        sink.close();

        ArgumentCaptor<List<DeployTaskLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(taskLogRepository).insert(captor.capture());
        assertEquals(2000, captor.getValue().get(0).getContent().length(), "overlong lines truncate to 2000 chars");
    }

    @Test
    void idleFlushShouldPersistBufferedLineWhenStepGoesQuiet() {
        sink.append("Pulling source ...");
        // Below the line threshold, and the time threshold inside append is only checked when a new line arrives: the silent window would never persist
        verify(taskLogRepository, never()).insert(anyList());

        TaskLogSink.flushIdleBuffers();

        // Reopening the log drawer reads from the DB, so the fallback flush must backfill already-broadcast history
        ArgumentCaptor<List<DeployTaskLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(taskLogRepository, times(1)).insert(captor.capture());
        assertEquals("Pulling source ...", captor.getValue().get(0).getContent());
    }

    @Test
    void idleFlushShouldSkipSinkWithEmptyBuffer() {
        sink.append("line-1");
        sink.flush();

        // The buffer is already empty: the periodic scan must not run another batched insert
        TaskLogSink.flushIdleBuffers();

        verify(taskLogRepository, times(1)).insert(anyList());
    }

    @Test
    void endStepShouldPersistStepTailLines() {
        sink.beginStep(2);
        sink.append("last line before the step wraps up");

        sink.endStep();

        ArgumentCaptor<List<DeployTaskLog>> captor = ArgumentCaptor.forClass(List.class);
        verify(taskLogRepository, times(1)).insert(captor.capture());
        assertEquals(2, captor.getValue().get(0).getStepNo());
        assertEquals("last line before the step wraps up", captor.getValue().get(0).getContent());
    }

    @Test
    void closedSinkShouldLeaveIdleFlushRegistry() {
        sink.close();
        sink.append("a late line after close");

        TaskLogSink.flushIdleBuffers();

        // close has deregistered the sink: the task is finished and must not be picked up by the periodic scan again (the buffer was empty at wrap-up, so nothing persists)
        verify(taskLogRepository, never()).insert(anyList());
    }
}
