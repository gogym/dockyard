package com.dockyard.server.config;

import lombok.Data;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.Map;

/**
 * DockYard deploy platform properties
 */
@Data
@Component
@ConfigurationProperties(prefix = "dockyard.jenkins")
public class JenkinsProperties {

    /**
     * Credential encryption master key (optional). Falls back to the DOCKYARD_JENKINS_CRED_KEY
     * env var; when unset too, a key is generated on first startup and persisted to
     * ~/.dockyard/cred.key
     */
    private String credKey;

    /**
     * Admin console login username (no default).
     * Production must inject it via DOCKYARD_JENKINS_LOGIN_USERNAME; dev/test profiles provide
     * "local-only" defaults. When unset, AuthService#loginByConfigAccount treats the config
     * super-admin fallback as disabled, and the InsecureDefaultsChecker startup self-check
     * blocks startup.
     */
    private String loginUsername;

    /**
     * Admin console login password (no default).
     * Production must inject it via DOCKYARD_JENKINS_LOGIN_PASSWORD; dev/test profiles provide
     * "local-only" defaults. No code path may fall back to a repo-history default password.
     */
    private String loginPassword;

    /**
     * Skip the login slider captcha (local development / E2E smoke only; production must keep false)
     */
    private boolean captchaDisabled = false;

    /**
     * Endpoint access-policy coverage check mode: fail (default, startup fails) / warn (log only)
     * / off (skip). Whatever the value, the runtime interceptor is deny-by-default; this switch
     * only controls whether startup is blocked.
     */
    private String permissionCoverage = "fail";

    /**
     * Deploy task executor core pool size
     */
    private int executorCoreSize = 2;

    /**
     * Deploy task executor max pool size
     */
    private int executorMaxSize = 4;

    /**
     * Max allowed running time per task in seconds (configured version of the former
     * hardcoded 30-minute cap). The timeout only interrupts tasks running on this instance;
     * legitimately slow builds are no longer killed unconditionally - use the per-service
     * override below when needed
     */
    private int executorMaxRunningSeconds = 1800;

    /**
     * Per-service max running time override: key = service key (serviceName), value = seconds;
     * services not present use the default. Kept in properties rather than the service table
     * on purpose: adding a column to the service table touches the shared entity layer, and
     * this switch should not spread that cross-module change
     */
    private Map<String, Integer> executorMaxRunningSecondsByService = new HashMap<>();

    /**
     * Deploy lease duration (seconds): the grace period after which other instances may preempt
     * a service mutex key when the owner's heartbeat renewal fails. Must be at least twice the
     * watchdog interval, otherwise an active task's lease expires between two heartbeats and
     * gets wrongly collected or preempted
     */
    private int leaseSeconds = 180;

    /**
     * Watchdog schedule interval (seconds): the single cadence shared by timeout checks, lease
     * heartbeat renewal, cross-instance cancel polling and stale lease sweeping
     */
    private int watchdogIntervalSeconds = 60;

    /**
     * Orphan task collection threshold (seconds): when a task's lease has expired or been taken
     * over, its status must stay unchanged longer than this before being marked interrupted,
     * leaving headroom for heartbeat delay and cross-node clock skew
     */
    private int staleTaskThresholdSeconds = 60;

    /**
     * SSE log stream idle timeout (seconds): recovers connections left behind by browsers
     * closed without notice or proxy half-opens. The frontend EventSource reconnects
     * automatically (re-sending end based on the task's current state), so this only needs to
     * exceed the longest no-output window of a single normal step; default 30 minutes
     */
    private int sseTimeoutSeconds = 1800;

    /**
     * SSE heartbeat interval (seconds): reverse proxies (nginx drops idle connections after
     * 60s by default) would cut off byte-silent log streams, so a comment line is sent
     * periodically to keep them alive; <= 0 disables the heartbeat
     */
    private int sseHeartbeatSeconds = 25;

    /**
     * SSE idle timeout in milliseconds, converted from {@code sseTimeoutSeconds}; <= 0 means no timeout
     */
    public long sseTimeoutMillis() {
        return sseTimeoutSeconds <= 0 ? 0L : sseTimeoutSeconds * 1000L;
    }

    /**
     * SSH connect timeout (ms)
     */
    private int sshConnectTimeout = 10000;

    /**
     * SSH keepalive interval (seconds)
     */
    private int sshKeepAliveInterval = 60;

    /**
     * Enable scheduled server resource collection (off by default to avoid extra load on targets)
     */
    private boolean monitorEnabled = false;

    /**
     * Resource collection interval (seconds)
     */
    private int monitorIntervalSeconds = 60;

    /**
     * Metric history retention days (older rows are cleaned up automatically)
     */
    private int monitorRetentionDays = 7;

    /**
     * Service health patrol switch (off by default)
     */
    private boolean patrolEnabled = false;

    /**
     * Health patrol interval (seconds)
     */
    private int patrolIntervalSeconds = 600;

    /**
     * Allow falling back to repo-history default secrets at startup (default JWT secret, the
     * leaked default admin password such as jenkins@2026, etc.).
     * Default false: production and CI must inject real env vars; every known default value
     * blocks startup via {@code InsecureDefaultsChecker}.
     * Only for a one-off local run, use -Ddockyard.jenkins.insecure-defaults-allowed=true;
     * never carry this switch into the prod profile.
     */
    private boolean insecureDefaultsAllowed = false;
}
