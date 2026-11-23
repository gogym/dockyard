package com.dockyard.server.module.deploy.engine;

import com.dockyard.server.ssh.CommandRunner;
import com.dockyard.server.ssh.CommandValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * Service health checker: polls the health check URL with curl on the target server
 */
@Component
@RequiredArgsConstructor
public class HealthChecker {

    /**
     * Poll until the service is healthy; throws on timeout
     *
     * @param runner          remote command runner (target server)
     * @param url             health check URL (from the target server's local perspective)
     * @param timeoutSeconds  total timeout (seconds)
     * @param intervalSeconds polling interval (seconds)
     */
    public void waitHealthy(CommandRunner runner, String url, int timeoutSeconds, int intervalSeconds,
                            TaskLogSink sink) throws Exception {
        CommandValidator.validateUrl(url, "health check URL");
        long deadline = System.currentTimeMillis() + timeoutSeconds * 1000L;
        sink.append("");
        sink.append(">>> [health check] " + url + " (timeout " + timeoutSeconds + "s, interval " + intervalSeconds + "s)");
        int attempt = 0;
        while (System.currentTimeMillis() < deadline) {
            attempt++;
            if (Thread.currentThread().isInterrupted()) {
                throw new IllegalStateException("Task has been manually canceled");
            }
            int exit = runner.run("curl -f -s -o /dev/null -m 5 " + url, line -> { });
            if (exit == 0) {
                sink.append(">>> [health check] service healthy (probe #" + attempt + ")");
                return;
            }
            sink.append(">>> [health check] probe #" + attempt + " failed, retrying in " + intervalSeconds + "s...");
            Thread.sleep(intervalSeconds * 1000L);
        }
        throw new IllegalStateException("Health check timed out (not healthy within " + timeoutSeconds + "s)");
    }
}
