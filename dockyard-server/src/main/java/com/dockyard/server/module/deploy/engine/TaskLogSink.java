package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.domain.entity.DeployTaskLog;
import com.dockyard.server.module.deploy.repository.DeployTaskLogRepository;
import lombok.extern.slf4j.Slf4j;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Task log collector
 * <p>
 * One instance per running task: assigns line numbers, pushes lines to SSE in real time, and persists in
 * batches (every 50 lines or 500ms since the last flush), plus an idle-period fallback flush
 * ({@link #startIdleFlusher()}); otherwise steps with no output for a long time would keep their logs
 * buffered in memory indefinitely
 */
@Slf4j
public class TaskLogSink implements AutoCloseable {

    /** Line threshold for batch persistence */
    private static final int BATCH_SIZE = 50;
    /** Persistence time threshold (ms): the batch trigger on append, and the idle-flusher polling interval */
    private static final long FLUSH_INTERVAL_MS = 500;
    /** Max length of a single log line */
    private static final int MAX_LINE_LENGTH = 2000;

    /** Collectors that are running (registered on construction, removed on close); the idle flusher polls their buffers */
    private static final Set<TaskLogSink> RUNNING = ConcurrentHashMap.newKeySet();

    /** Idle-period fallback flush thread: started/stopped with the deploy task engine lifecycle */
    private static ScheduledExecutorService idleFlusher;

    private final Long taskId;
    private final DeployTaskLogRepository taskLogRepository;
    private final LogStreamService logStreamService;

    private final AtomicInteger lineNo = new AtomicInteger(0);
    private final List<DeployTaskLog> buffer = new ArrayList<>();
    private long lastFlushAt = System.currentTimeMillis();

    /** Step number currently running on this thread (ThreadLocal: with parallel steps, each thread's lines belong to its own step) */
    private final ThreadLocal<Integer> currentStepNo = new ThreadLocal<>();

    public TaskLogSink(Long taskId, DeployTaskLogRepository taskLogRepository,
                       LogStreamService logStreamService) {
        this.taskId = taskId;
        this.taskLogRepository = taskLogRepository;
        this.logStreamService = logStreamService;
        RUNNING.add(this);
    }

    /**
     * Starts the idle-period fallback flush thread (called once when the deploy task engine initializes)
     * <p>
     * The time threshold in append is only checked "while new lines keep arriving": when a step produces no
     * output for a long time (git clone prints no progress on a non-tty channel, mvn dependency downloads go
     * silent), the buffer is never persisted; but reopening the log drawer and SSE replay both read from the
     * database, so the user sees "the history I just read is blank"
     */
    public static synchronized void startIdleFlusher() {
        if (idleFlusher != null) {
            return;
        }
        idleFlusher = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "task-log-idle-flush");
            thread.setDaemon(true);
            return thread;
        });
        idleFlusher.scheduleWithFixedDelay(TaskLogSink::flushIdleBuffers,
                FLUSH_INTERVAL_MS, FLUSH_INTERVAL_MS, TimeUnit.MILLISECONDS);
    }

    public static synchronized void stopIdleFlusher() {
        if (idleFlusher != null) {
            idleFlusher.shutdownNow();
            idleFlusher = null;
        }
    }

    /**
     * Persists the buffered logs of running tasks: called periodically by the idle flusher; unit tests call it
     * directly to verify the effect
     * <p>
     * A single exception must not escape the periodic task: scheduleWithFixedDelay permanently cancels further
     * scheduling as soon as it sees one thrown
     */
    static void flushIdleBuffers() {
        for (TaskLogSink sink : RUNNING) {
            try {
                sink.flushIfBuffered();
            } catch (Exception e) {
                log.warn("Failed to idle-flush task logs, taskId={}", sink.taskId, e);
            }
        }
    }

    /**
     * Marks the start of a step on the current thread: subsequent lines of this thread belong to that step
     */
    public void beginStep(Integer stepNo) {
        this.currentStepNo.set(stepNo);
    }

    /**
     * Marks the end of a step on the current thread: subsequent lines of this thread (task header/footer)
     * belong to no step
     */
    public void endStep() {
        this.currentStepNo.remove();
        // Step boundaries flush immediately: the last lines of a step should not wait for the next log line (or task teardown) to reach the database
        flushIfBuffered();
    }

    /**
     * Appends one log line (attributed to the current thread's step)
     */
    public synchronized void append(String content) {
        append(content, currentStepNo.get());
    }

    /**
     * Appends one line attributed to the given step: must be used when logs are delivered from a non-worker
     * thread
     * <p>
     * The step number is a ThreadLocal and is empty on threads like SSH output callbacks and transfer
     * heartbeats; calling {@link #append(String)} directly would drop those lines as "no-step" lines
     * (step section headers and "first line for locating the failed step" both rely on it)
     */
    public synchronized void append(String content, Integer stepNo) {
        if (content == null) {
            return;
        }
        int no = lineNo.incrementAndGet();
        DeployTaskLog logLine = new DeployTaskLog();
        logLine.setTaskId(taskId);
        logLine.setLineNo(no);
        logLine.setStepNo(stepNo);
        logLine.setContent(content.length() > MAX_LINE_LENGTH ? content.substring(0, MAX_LINE_LENGTH) : content);
        logLine.setLogTime(LocalDateTime.now());
        buffer.add(logLine);
        logStreamService.broadcast(logLine);
        if (buffer.size() >= BATCH_SIZE || System.currentTimeMillis() - lastFlushAt >= FLUSH_INTERVAL_MS) {
            flush();
        }
    }

    /** Step number of the current thread: take it before logging across threads, then pass to {@link #append(String, Integer)} to keep attribution */
    public Integer currentStepNo() {
        return currentStepNo.get();
    }

    /** Flushes only when buffered: keeps the idle-flusher scan from spending a database roundtrip on tasks with no output for the step */
    private synchronized void flushIfBuffered() {
        if (!buffer.isEmpty()) {
            flush();
        }
    }

    /**
     * Persists the buffered logs in one batch: a single batched insert instead of per-row inserts; otherwise
     * log writes of long-running tasks multiply the output callback thread's blocking on database roundtrips
     */
    public synchronized void flush() {
        if (buffer.isEmpty()) {
            return;
        }
        List<DeployTaskLog> batch = new ArrayList<>(buffer);
        buffer.clear();
        lastFlushAt = System.currentTimeMillis();
        try {
            taskLogRepository.insert(batch);
        } catch (Exception e) {
            log.error("Failed to persist task logs, taskId={} lines={}", taskId, batch.size(), e);
        }
    }

    /**
     * The max line number assigned so far
     */
    public int currentLineNo() {
        return lineNo.get();
    }

    @Override
    public void close() {
        RUNNING.remove(this);
        flush();
    }
}
