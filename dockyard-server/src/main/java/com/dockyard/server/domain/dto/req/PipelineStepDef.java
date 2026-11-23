package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;
import java.util.Map;
import java.util.Set;

/**
 * Pipeline step definition (one step in the service config).
 * <p>
 * The type whitelist and each type's required config fields are defined in
 * {@link #validate()}; sensitive fields in config (git_checkout.token, docker_login.password)
 * must be stored as {@code enc:}-prefixed ciphertext.
 */
@Data
public class PipelineStepDef implements Serializable {

    private static final long serialVersionUID = 1L;

    /** Step type whitelist. */
    public static final Set<String> TYPES = Set.of(
            "git_checkout", "script", "docker_login", "docker_build",
            "docker_push", "docker_run", "compose_deploy", "health_check",
            "deploy_files", "remote_script", "image_transfer");

    /**
     * Step type.
     */
    private String type;

    /**
     * Step name (displayed on the page).
     */
    private String name;

    /**
     * Step config (fields per type are documented in the platform docs).
     */
    private Map<String, Object> config;

    /**
     * Execution condition expression (optional, empty = always run): first substitutes
     * ${DEPLOY_TAG}/${PROFILE}/${SERVICE_NAME} and service-level variables, then supports
     * three judgment forms: ==, !=, contains(A, B).
     */
    private String condition;

    /**
     * Failure tolerance (optional): true = a step failure does not stop the pipeline; the
     * failure is recorded and later steps continue.
     */
    private Boolean continueOnError;

    /**
     * Manual confirmation gate (optional): true = when execution reaches this step, the task
     * pauses into pending approval and resumes from this step's breakpoint after approval.
     */
    private Boolean manualConfirm;

    /**
     * Max execution time of a single step attempt (seconds, optional): on timeout the
     * execution thread is interrupted and the command aborted, and the attempt counts as
     * failed; empty/0 = unlimited. The health_check's own polling timeout
     * (config.timeoutSeconds) is unaffected.
     */
    private Integer timeoutSeconds;

    /**
     * Failure retry count (optional, extra attempts): 0/empty = no retry; manual cancellation
     * does not trigger retries, timeouts count as failures for retry purposes.
     */
    private Integer retryCount;

    /**
     * Retry interval in seconds (optional): default 10, effective only when retryCount > 0.
     */
    private Integer retryIntervalSeconds;

    /**
     * Parallel group number (optional): consecutive steps with the same group number run in
     * parallel during orchestration, and later steps continue after all of them finish;
     * empty/0 = serial. When parallel steps share a target server, watch for operation
     * mutual exclusion (e.g. two compose up on the same service at once).
     */
    private Integer parallelGroup;

    /**
     * Length caps for key config entries (scalar values such as paths/URLs/image names/
     * credential references that end up concatenated into shell commands and request URLs).
     * <p>
     * config is a free Map that Bean Validation annotations cannot cover, so the step
     * validation must catch it; token/password (returned as enc: ciphertext) and
     * commands/files (script bodies) are not in this table and have their own caps.
     */
    private static final Map<String, Integer> SCALAR_LIMITS = Map.ofEntries(
            Map.entry("repoUrl", 512), Map.entry("branch", 128), Map.entry("workspace", 255),
            Map.entry("workDir", 255), Map.entry("deployDir", 255), Map.entry("contextDir", 255),
            Map.entry("dockerfile", 255), Map.entry("dockerfileContent", 8192),
            Map.entry("imageName", 255), Map.entry("image", 255),
            Map.entry("registry", 255), Map.entry("url", 512), Map.entry("credential", 64),
            Map.entry("username", 128), Map.entry("scope", 128), Map.entry("where", 16),
            Map.entry("mode", 16), Map.entry("transport", 16));

    /**
     * Validates the step definition (type whitelist + required fields per type).
     */
    public void validate() {
        if (condition != null && condition.length() > 200) {
            throw new IllegalArgumentException("Step [" + name + "] condition expression is too long (limit 200 characters)");
        }
        if (timeoutSeconds != null && (timeoutSeconds < 10 || timeoutSeconds > 7200)) {
            throw new IllegalArgumentException("Step [" + name + "] timeout must be between 10 and 7200 seconds");
        }
        if (retryCount != null && (retryCount < 0 || retryCount > 10)) {
            throw new IllegalArgumentException("Step [" + name + "] retry count must be between 0 and 10");
        }
        if (retryIntervalSeconds != null && (retryIntervalSeconds < 1 || retryIntervalSeconds > 600)) {
            throw new IllegalArgumentException("Step [" + name + "] retry interval must be between 1 and 600 seconds");
        }
        if (type == null || !TYPES.contains(type)) {
            throw new IllegalArgumentException("Invalid step type: " + type + ", only " + TYPES + " are supported");
        }
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Step name must not be empty");
        }
        if (name.length() > 64) {
            throw new IllegalArgumentException("Step name must be at most 64 characters");
        }
        if (config == null) {
            throw new IllegalArgumentException("Step [" + name + "] is missing config");
        }
        switch (type) {
            case "git_checkout" -> {
                require("repoUrl");
                require("branch");
                require("workspace");
                // At least one of token and credential (credential-store reference preferred)
                if (missing("token") && missing("credential")) {
                    throw new IllegalArgumentException("Step [" + name + "] requires a token or a credential-store reference (credential)");
                }
            }
            case "script" -> {
                Object commands = config.get("commands");
                if (!(commands instanceof java.util.List<?> list) || list.isEmpty()) {
                    throw new IllegalArgumentException("Step [" + name + "] requires a commands array");
                }
                // Where to run: local = platform local (default), build = build machine, target = target server
                Object where = config.get("where");
                if (where != null && !Set.of("local", "build", "target").contains(String.valueOf(where))) {
                    throw new IllegalArgumentException("Step [" + name + "] has an invalid execution location (local/build/target)");
                }
            }
            case "docker_login" -> {
                require("registry");
                // With a credential-store reference, username/password come from the credential; inline form requires them
                if (missing("credential")) {
                    require("username");
                    require("password");
                }
            }
            case "docker_build" -> {
                require("contextDir");
                require("imageName");
            }
            case "docker_push" -> require("imageName");
            case "docker_run" -> {
                Object command = config.get("command");
                if (!(command instanceof java.util.List<?> commandList) || commandList.isEmpty()) {
                    throw new IllegalArgumentException("Step [" + name + "] requires a command array");
                }
                // Dual mode: host = build via host toolchain (toolchain required); container/default = build in a container (image required)
                if ("host".equals(config.get("mode"))) {
                    Object toolchainIds = config.get("toolchainIds");
                    if (!(toolchainIds instanceof java.util.List<?> ids) || ids.isEmpty()) {
                        throw new IllegalArgumentException("Step [" + name + "] host toolchain mode requires at least one toolchain");
                    }
                } else {
                    require("image");
                }
            }
            case "compose_deploy" -> require("deployDir");
            case "health_check" -> require("url");
            case "deploy_files" -> {
                // The files list is delivered with the step (may differ per step); deployDir is an optional override only
                Object deployDir = config.get("deployDir");
                if (deployDir != null && !String.valueOf(deployDir).isBlank()
                        && !String.valueOf(deployDir).trim().startsWith("/")) {
                    throw new IllegalArgumentException("Step [" + name + "] deploy directory must be an absolute path");
                }
                // Deploy files are delivered with the step config (files); falls back to the service-level deployFiles for older services when empty
                Object files = config.get("files");
                if (files != null && !(files instanceof java.util.List<?>)) {
                    throw new IllegalArgumentException("Step [" + name + "] deploy files config must be an array");
                }
            }
            case "remote_script" -> {
                Object commands = config.get("commands");
                if (!(commands instanceof java.util.List<?> list) || list.isEmpty()) {
                    throw new IllegalArgumentException("Step [" + name + "] requires a commands array");
                }
            }
            case "image_transfer" -> {
                // Direct image transfer: saved on the build machine, loaded on the target machine, bypassing the registry
                require("imageName");
                Object transport = config.get("transport");
                if (transport != null && !Set.of("sftp", "stream").contains(String.valueOf(transport))) {
                    throw new IllegalArgumentException("Step [" + name + "] has an invalid transport (sftp/stream)");
                }
            }
            default -> throw new IllegalArgumentException("Invalid step type: " + type);
        }
        checkScalarLimits();
    }

    /**
     * Scalar config length cap check (placed after type validation so structural errors
     * surface first).
     */
    private void checkScalarLimits() {
        for (Map.Entry<String, Object> entry : config.entrySet()) {
            Integer limit = SCALAR_LIMITS.get(entry.getKey());
            if (limit == null || !(entry.getValue() instanceof String value) || value.length() <= limit) {
                continue;
            }
            throw new IllegalArgumentException("Step [" + name + "] config " + entry.getKey()
                    + " is too long (limit " + limit + " characters)");
        }
    }

    private void require(String key) {
        Object value = config.get(key);
        if (value == null || String.valueOf(value).isBlank()) {
            throw new IllegalArgumentException("Step [" + name + "] is missing required config: " + key);
        }
    }

    /**
     * Whether the config entry is missing (null or blank).
     */
    private boolean missing(String key) {
        Object value = config.get(key);
        return value == null || String.valueOf(value).isBlank();
    }
}
