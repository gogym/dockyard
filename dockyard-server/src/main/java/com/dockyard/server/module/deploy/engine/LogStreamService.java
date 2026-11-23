package com.dockyard.server.module.deploy.engine;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.domain.entity.DeployTaskLog;
import com.dockyard.server.domain.dto.resp.TaskStepResp;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * SSE real-time log streaming service
 * <p>
 * Maintains the taskId → subscriber (SseEmitter) list mapping; multiple clients can watch the
 * same task's log simultaneously
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LogStreamService {

    private static final DateTimeFormatter LOG_TIME_FORMATTER = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /** Reuses the container ObjectMapper: EventSource bypasses axios parsing, so the pushed format must match the HTTP response */
    private final ObjectMapper objectMapper;

    private final JenkinsProperties properties;

    private final Map<Long, List<SseEmitter>> emitterMap = new ConcurrentHashMap<>();

    /** Heartbeat scheduler thread (single, shared service-wide); not created when the heartbeat interval is 0 */
    private ScheduledExecutorService heartbeat;

    /**
     * Idle-connection backstop: reverse proxies cut SSE connections with no bytes for a while
     * (Nginx defaults to 60s); silent build phases (e.g. long compiles with no output) rely on
     * this to keep the connection alive
     */
    @PostConstruct
    void startHeartbeat() {
        int seconds = properties.getSseHeartbeatSeconds();
        if (seconds <= 0) {
            return;
        }
        heartbeat = Executors.newSingleThreadScheduledExecutor(runnable -> {
            Thread thread = new Thread(runnable, "deploy-log-sse-heartbeat");
            thread.setDaemon(true);
            return thread;
        });
        heartbeat.scheduleAtFixedRate(this::sendHeartbeats, seconds, seconds, TimeUnit.SECONDS);
    }

    @PreDestroy
    void stopHeartbeat() {
        if (heartbeat != null) {
            heartbeat.shutdownNow();
        }
    }

    private void sendHeartbeats() {
        try {
            emitterMap.forEach((taskId, emitters) -> {
                for (SseEmitter emitter : emitters) {
                    try {
                        emitter.send(SseEmitter.event().comment("ping"));
                    } catch (Exception e) {
                        detach(taskId, emitter);
                    }
                }
            });
        } catch (Exception e) {
            log.debug("SSE heartbeat send failed", e);
        }
    }

    /**
     * Subscribes to the task log stream: replays history first; if the task has ended, sends the
     * end event and closes
     * <p>
     * The subscriber registers before history is replayed, so a log pushed in between may duplicate
     * a few lines; the frontend dedupes by lineNo
     *
     * @param taskId    task ID
     * @param history   history logs (already in ascending line order)
     * @param endStatus final status when the task has ended (success/failed/canceled), null while running
     */
    public SseEmitter subscribe(Long taskId, List<DeployTaskLog> history, String endStatus) {
        SseEmitter emitter = new SseEmitter(properties.sseTimeoutMillis());
        List<SseEmitter> emitters = emitterMap.computeIfAbsent(taskId, k -> new CopyOnWriteArrayList<>());
        emitters.add(emitter);
        Runnable detach = () -> detach(taskId, emitter);
        emitter.onCompletion(detach);
        emitter.onTimeout(detach);
        emitter.onError(e -> detach.run());
        try {
            for (DeployTaskLog logLine : history) {
                sendLog(emitter, logLine);
            }
            if (endStatus != null) {
                sendEnd(emitter, endStatus);
                emitter.complete();
            }
        } catch (Exception e) {
            detach.run();
            // Connections that can no longer receive must be finalized, otherwise the SSE hangs and the frontend believes the log is still live
            emitter.complete();
            log.warn("Failed to push history logs taskId={}", taskId, e);
        }
        return emitter;
    }

    /**
     * Detaches a subscriber and removes the mapping when a task has no subscribers left
     * (otherwise every task watched once leaves an empty list behind and emitterMap grows forever)
     */
    private void detach(Long taskId, SseEmitter emitter) {
        emitterMap.computeIfPresent(taskId, (key, list) -> {
            list.remove(emitter);
            return list.isEmpty() ? null : list;
        });
    }

    /**
     * Broadcasts one log line to all subscribers of the task
     */
    public void broadcast(DeployTaskLog logLine) {
        List<SseEmitter> emitters = emitterMap.get(logLine.getTaskId());
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                sendLog(emitter, logLine);
            } catch (Exception e) {
                detach(logLine.getTaskId(), emitter);
                log.debug("SSE push failed, detaching subscriber taskId={}", logLine.getTaskId());
            }
        }
    }

    /**
     * Sends the end event to all subscribers and closes the connections when the task finishes
     */
    public void sendEnd(Long taskId, String status) {
        List<SseEmitter> emitters = emitterMap.remove(taskId);
        if (emitters == null) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                emitter.send(SseEmitter.event().name("end")
                        .data(objectMapper.writeValueAsString(Map.of("status", status)),
                                MediaType.APPLICATION_JSON));
                emitter.complete();
            } catch (Exception e) {
                log.debug("SSE end event push failed taskId={}", taskId);
            }
        }
    }

    private void sendEnd(SseEmitter emitter, String status) throws Exception {
        emitter.send(SseEmitter.event().name("end")
                .data(objectMapper.writeValueAsString(Map.of("status", status)),
                        MediaType.APPLICATION_JSON));
    }

    private void sendLog(SseEmitter emitter, DeployTaskLog logLine) throws Exception {
        String json = objectMapper.writeValueAsString(Map.of(
                "lineNo", logLine.getLineNo(),
                "content", logLine.getContent(),
                "stepNo", logLine.getStepNo() == null ? 0 : logLine.getStepNo(),
                "logTime", logLine.getLogTime() == null ? "" : logLine.getLogTime().format(LOG_TIME_FORMATTER)));
        emitter.send(SseEmitter.event().name("log").data(json, MediaType.APPLICATION_JSON));
    }

    /**
     * Broadcasts step status changes to all subscribers of the task (SSE event name step)
     */
    public void sendStep(Long taskId, TaskStepResp step) {
        List<SseEmitter> emitters = emitterMap.get(taskId);
        if (emitters == null || emitters.isEmpty()) {
            return;
        }
        for (SseEmitter emitter : emitters) {
            try {
                String json = objectMapper.writeValueAsString(step);
                emitter.send(SseEmitter.event().name("step").data(json, MediaType.APPLICATION_JSON));
            } catch (Exception e) {
                detach(taskId, emitter);
                log.debug("SSE step push failed, detaching subscriber taskId={}", taskId);
            }
        }
    }
}
