package com.dockyard.server.module.deploy.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.config.JenkinsProperties;
import com.dockyard.server.module.service.repository.DeployServiceRepository;
import com.dockyard.server.module.server.service.DeployServerManager;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.ssh.LocalCommandRunner;
import com.dockyard.server.ssh.LocalShell;
import com.dockyard.server.ssh.SshExecutor;
import com.dockyard.server.domain.entity.DeployServer;
import com.dockyard.server.domain.entity.DeployService;
import com.jcraft.jsch.Session;
import jakarta.annotation.PreDestroy;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Container runtime log service: pull mode (docker compose logs --tail) and SSE live tracking
 * (docker compose logs -f).
 * <p>
 * Local execution goes through a local process (Git Bash/cmd adaptation); remote build machines go
 * through SSH. When the client disconnects or a send fails, the child process is force-killed / the
 * SSH session is disconnected, so <code>-f</code> tracking processes cannot hang around and pile up
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class ContainerLogService {

    /** Default number of lines to pull */
    private static final int DEFAULT_TAIL = 500;

    /** Tail cap (prevents blowing up memory/bandwidth in one pull) */
    private static final int MAX_TAIL = 5000;

    /**
     * Cap on concurrently tracked log streams: each stream holds a thread long-term plus a child
     * process/SSH session; without the cap, multiple browser windows would drag the server down
     * (previously every request new'd a Thread with no concurrency bound)
     */
    private static final int MAX_CONCURRENT_STREAMS = 16;

    /**
     * Shared tracking thread pool: SynchronousQueue + max threads = "start a thread right away or reject";
     * queued streams would surface on the frontend as a connection that never opens with no reason
     */
    private final ExecutorService streamExecutor = new ThreadPoolExecutor(0, MAX_CONCURRENT_STREAMS,
            60L, TimeUnit.SECONDS, new SynchronousQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "container-log-stream");
                thread.setDaemon(true);
                return thread;
            });

    private final DeployServiceRepository serviceRepository;
    private final DeployServerManager serverManager;
    private final SshExecutor sshExecutor;
    private final JenkinsProperties properties;
    /** Reuses the container's ObjectMapper: same source as the task log stream, per-line explicit JSON encoding, the frontend uniformly restores via JSON.parse */
    private final ObjectMapper objectMapper;

    /**
     * Pull logs: docker compose logs --tail N (covers all containers of the service, with container-name prefixes)
     */
    public Map<String, Object> logs(Long serverId, Long serviceId, Integer tail) {
        DeployService service = mustGetService(serviceId);
        CommandValidator.validateDeployDir(service.getDeployDir());
        int lines = normalizeTail(tail);
        boolean local = serverManager.isLocal(serverId);
        DeployServer server = loadServer(serverId, local);
        List<String> output = new ArrayList<>();
        try {
            if (local) {
                new LocalCommandRunner().withWorkDir(service.getDeployDir())
                        .run(logCommand(service, lines, false), output::add);
            } else {
                DeployServerManager.ServerWithCredential sw = serverManager.loadWithCredential(serverId);
                sshExecutor.executeOnce(server, sw.plainCredential(),
                        logCommand(service, lines, false), output::add);
            }
        } catch (IllegalArgumentException | IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("Failed to fetch container logs: " + e.getMessage(), e);
        }
        return Map.of("lines", output);
    }

    /**
     * SSE live tracking: docker compose logs -f (tail first replays history, then keeps following)
     * <p>
     * End protocol: an end event is sent when the command finishes or the connection drops; the frontend
     * closes the EventSource on receipt
     */
    public SseEmitter stream(Long serverId, Long serviceId, Integer tail) {
        DeployService service = mustGetService(serviceId);
        CommandValidator.validateDeployDir(service.getDeployDir());
        int lines = normalizeTail(tail);
        boolean local = serverManager.isLocal(serverId);
        DeployServer server = loadServer(serverId, local);
        String command = logCommand(service, lines, true);
        String label = server.getName() + "@" + service.getName();

        SseEmitter emitter = new SseEmitter(properties.sseTimeoutMillis());
        StreamHandle handle = new StreamHandle();
        // Cleanup fallback for client disconnect/timeout: registered before the stream is built so an
        // instantly-ending stream cannot miss the force-kill
        emitter.onCompletion(handle::kill);
        emitter.onError(e -> handle.kill());
        emitter.onTimeout(handle::kill);
        boolean rejected = false;
        try {
            if (local) {
                // Local: start a local process and keep reading stdout (docker logs -f never exits; terminated via destroy)
                Process proc = new LocalCommandRunner().withWorkDir(service.getDeployDir())
                        .startBinary(command, line -> sendSse(handle, emitter, "[stderr] " + line));
                handle.process = proc;
                rejected = !submit(() -> readProcessToSse(handle, emitter, proc, label));
            } else {
                DeployServerManager.ServerWithCredential sw = serverManager.loadWithCredential(serverId);
                Session session = sshExecutor.openSession(server, sw.plainCredential());
                handle.session = session;
                rejected = !submit(() -> {
                    try {
                        // execute blocks reading until the command ends or the session is disconnected (the only exit for a killed tracking process)
                        sshExecutor.execute(session, command, line -> sendSse(handle, emitter, line));
                    } catch (Exception e) {
                        log.debug("Container log SSH tracking ended: {} - {}", label, e.getMessage());
                    } finally {
                        finishStream(handle, emitter, label);
                    }
                });
            }
        } catch (Exception e) {
            handle.kill();
            throw new IllegalStateException("Failed to establish the container log stream: " + e.getMessage(), e);
        }
        if (rejected) {
            // The started process/session must be killed first, otherwise nobody reads it while it lingers forever
            handle.kill();
            log.warn("Container log stream concurrency cap reached, rejecting tracking: {}", label);
            return busyEmitter(emitter);
        }
        log.info("Container log stream established: {} (follow)", label);
        return emitter;
    }

    /**
     * Submits a tracking task; returns false when concurrency is full so the caller cleans up and rejects
     */
    private boolean submit(Runnable task) {
        try {
            streamExecutor.execute(task);
            return true;
        } catch (RejectedExecutionException e) {
            return false;
        }
    }

    /**
     * Response when concurrency is full: pushes one hint line following the normal end protocol, so the
     * frontend's existing rendering shows the reason
     */
    private SseEmitter busyEmitter(SseEmitter emitter) {
        try {
            String message = "Log tracking concurrency cap reached (" + MAX_CONCURRENT_STREAMS + " streams); close other log windows and retry";
            emitter.send(SseEmitter.event().name("log").data(
                    objectMapper.writeValueAsString(message), MediaType.APPLICATION_JSON));
            emitter.send(SseEmitter.event().name("end").data("{\"done\":true}", MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            log.debug("Failed to send the container log stream rejection hint: {}", e.getMessage());
        }
        emitter.complete();
        return emitter;
    }

    @PreDestroy
    public void shutdownStreamExecutor() {
        // Tracking threads are all daemons and exit as their connections end; only the task entry point needs cutting off
        streamExecutor.shutdownNow();
    }

    /**
     * Forwards local process stdout to SSE line by line; sends the end event after the process exits
     */
    private void readProcessToSse(StreamHandle handle, SseEmitter emitter, Process proc, String label) {
        try (BufferedReader reader = new BufferedReader(
                new InputStreamReader(proc.getInputStream(), StandardCharsets.UTF_8))) {
            String line;
            while (!handle.closed.get() && (line = reader.readLine()) != null) {
                sendSse(handle, emitter, line);
            }
        } catch (Exception e) {
            log.debug("Container log local process reading ended: {} - {}", label, e.getMessage());
        } finally {
            finishStream(handle, emitter, label);
        }
    }

    /**
     * Stream wrap-up: sends the end event and completes (silent when already disconnected)
     */
    private void finishStream(StreamHandle handle, SseEmitter emitter, String label) {
        if (handle.closed.getAndSet(true)) {
            return;
        }
        try {
            emitter.send(SseEmitter.event().name("end").data("{\"done\":true}", MediaType.APPLICATION_JSON));
            emitter.complete();
            log.info("Container log stream ended: {}", label);
        } catch (Exception e) {
            log.debug("Container log stream wrap-up failed (the client may be gone): {} - {}", label, e.getMessage());
        }
    }

    /**
     * Single-line forwarding: JSON encoding keeps any character safe; a send failure means the client is
     * gone, terminating the tracking process immediately
     */
    private void sendSse(StreamHandle handle, SseEmitter emitter, String line) {
        if (handle.closed.get()) {
            return;
        }
        try {
            // Explicitly JSON-encode the whole line (a String body via StringHttpMessageConverter is output
            // verbatim without escaping); this both lets the frontend JSON.parse restore it and prevents
            // leading spaces/empty lines from breaking the SSE data frame
            String json = objectMapper.writeValueAsString(line);
            emitter.send(SseEmitter.event().name("log").data(json, MediaType.APPLICATION_JSON));
        } catch (Exception e) {
            log.debug("Container log send failed, terminating tracking: {}", e.getMessage());
            handle.kill();
        }
    }

    /**
     * The compose log command; the deploy dir has already passed the CommandValidator whitelist
     */
    private String logCommand(DeployService service, int lines, boolean follow) {
        return "cd " + LocalShell.quote(service.getDeployDir()) + " && docker compose logs "
                + (follow ? "-f " : "") + "--no-color --tail " + lines + " " + service.getName();
    }

    private int normalizeTail(Integer tail) {
        if (tail == null || tail <= 0) {
            return DEFAULT_TAIL;
        }
        return Math.min(tail, MAX_TAIL);
    }

    private DeployService mustGetService(Long serviceId) {
        DeployService service = serviceRepository.selectById(serviceId);
        if (service == null) {
            throw new IllegalArgumentException("Service not found: " + serviceId);
        }
        return service;
    }

    private DeployServer loadServer(Long serverId, boolean local) {
        DeployServer server = local ? serverManager.loadServer(serverId)
                : serverManager.loadWithCredential(serverId).server();
        if (server == null) {
            throw new IllegalArgumentException("Target server not found: " + serverId);
        }
        return server;
    }

    /**
     * Tracking handle: an atomic closed flag plus idempotent process/session force-kill
     */
    private static class StreamHandle {
        final AtomicBoolean closed = new AtomicBoolean(false);
        volatile Process process;
        volatile Session session;

        void kill() {
            if (closed.compareAndSet(false, true)) {
                Process proc = process;
                if (proc != null && proc.isAlive()) {
                    proc.destroyForcibly();
                }
                Session sess = session;
                if (sess != null) {
                    sess.disconnect();
                }
            }
        }
    }
}
