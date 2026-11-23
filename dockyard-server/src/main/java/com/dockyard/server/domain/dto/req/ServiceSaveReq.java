package com.dockyard.server.domain.dto.req;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import lombok.Data;

import java.io.Serializable;
import java.util.List;

/**
 * Service save request (create/update).
 */
@Data
public class ServiceSaveReq implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Service ID (required on update).
     */
    private Long id;

    @NotBlank(message = "Service identifier must not be empty")
    @Size(max = 64, message = "Service identifier must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]+$", message = "Service identifier allows only letters, digits, dot, underscore and hyphen")
    private String name;

    @Size(max = 64, message = "Display name must be at most 64 characters")
    private String displayName;

    /**
     * Deploy type: docker_compose / custom_script.
     */
    @NotBlank(message = "Deploy type must not be empty")
    @Pattern(regexp = "^(docker_compose|custom_script)$", message = "Deploy type supports only docker_compose or custom_script")
    private String deployType = "docker_compose";

    /**
     * Service type: backend / frontend / infra.
     */
    @Pattern(regexp = "^(backend|frontend|infra)$", message = "Service type supports only backend, frontend, infra")
    private String serviceType = "backend";

    /**
     * Deploy directory (docker compose project directory, e.g. /home/dockyard/deploy;
     * required for docker_compose).
     * <p>
     * The character set matches the runtime CommandValidator's directory whitelist: rejected
     * at save time, so invalid values never blow up mid-deploy.
     */
    @Size(max = 255, message = "Deploy directory must be at most 255 characters")
    @Pattern(regexp = "^$|^/[a-zA-Z0-9 ._\\-/]+$|^[a-zA-Z]:[\\\\/][a-zA-Z0-9 ._/\\\\\\-]+$",
            message = "Deploy directory must be an absolute path — Linux like /opt/app/deploy, Windows like D:\\tools\\deploy")
    private String deployDir;

    /**
     * Health check URL; empty = skip health check.
     */
    @Size(max = 255, message = "Health check URL must be at most 255 characters")
    @Pattern(regexp = "^$|^https?://[a-zA-Z0-9.:/_\\-]+$", message = "Health check URL supports only http/https and may contain only alphanumerics and .:/_-")
    private String healthCheckUrl;

    @Min(value = 10, message = "Health check timeout must be at least 10 seconds")
    @Max(value = 3600, message = "Health check timeout must be at most 1 hour")
    private Integer healthTimeoutSeconds = 300;

    @Min(value = 3, message = "Health check polling interval must be at least 3 seconds")
    @Max(value = 120, message = "Health check polling interval must be at most 120 seconds")
    private Integer healthIntervalSeconds = 10;

    /**
     * Default image version tag.
     */
    @Size(max = 64, message = "Default version tag must be at most 64 characters")
    @Pattern(regexp = "^[a-zA-Z0-9._-]*$", message = "Version tag allows only letters, digits, dot, underscore, hyphen")
    private String defaultTag = "latest";

    /**
     * Image tag environment variable name (the TAG variable referenced by this service in
     * docker-compose.yml, e.g. GATEWAY_IMAGE_TAG; leave empty when the image is fixed and
     * has no tag variable).
     */
    @Size(max = 64, message = "Tag variable name must be at most 64 characters")
    @Pattern(regexp = "^[A-Z][A-Z0-9_]*$|^$", message = "Tag variable name allows only uppercase letters, digits and underscore")
    private String tagEnvKey;

    /**
     * custom_script command sequence (JSON array string).
     */
    @Size(max = 20000, message = "Command sequence must be at most 20000 characters")
    private String scriptCommands;

    private Integer sortOrder = 0;

    @Size(max = 255, message = "Remark must be at most 255 characters")
    private String remark;

    /**
     * Pipeline step definitions (ordered; empty = the backend synthesizes default steps by
     * deployType).
     */
    private List<PipelineStepDef> pipelineSteps;

    /**
     * Service-level variable map (KEY-VALUE; referenced as ${KEY} in step configs).
     */
    private java.util.Map<String, String> variables;

    /**
     * Deploy files (persisted with the service; the deploy_files step delivers them into the
     * deploy directory; replaces manual copying of compose/.env/scripts).
     */
    private List<DeployFileDef> deployFiles;

    /**
     * Default deploy server ID (used by webhook/cron triggers).
     */
    private Long defaultServerId;

    /**
     * Build machine server ID (empty = build steps run on the platform local machine).
     */
    private Long buildServerId;

    /**
     * Webhook branch matching rule (empty = all; xxx* prefix wildcard; otherwise exact).
     */
    @Size(max = 128, message = "Branch matching rule must be at most 128 characters")
    private String webhookBranch;

    /**
     * Webhook trigger: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid webhook-enabled flag")
    @Max(value = 1, message = "Invalid webhook-enabled flag")
    private Integer webhookEnabled = 0;

    /**
     * Scheduled build cron expression (Spring 6-field, e.g. 0 0 2 * * *).
     */
    @Size(max = 64, message = "cron expression must be at most 64 characters")
    private String cronExpression;

    /**
     * Scheduled build: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid cron-enabled flag")
    @Max(value = 1, message = "Invalid cron-enabled flag")
    private Integer cronEnabled = 0;

    /**
     * Notify on successful deploys too: 1-on, 0-off.
     */
    private Integer notifySuccess = 0;

    /**
     * Selected global notification channel IDs (delivery targets for deploy success/failure
     * notifications).
     */
    private List<Long> notifyChannelIds;

    /**
     * Deploy requires approval: 1-on (the task first enters pending approval), 0-off.
     */
    private Integer approvalRequired = 0;

    /**
     * Auto-clean the local workspace after successful deploys: 1-on, 0-off.
     */
    private Integer cleanWorkspace = 0;

    /**
     * Auto-rollback to the previous successful version on deploy failure: 1-on, 0-off.
     */
    private Integer autoRollback = 0;

    /**
     * Status: 1-enabled, 0-disabled.
     */
    @Min(value = 0, message = "Invalid status")
    @Max(value = 1, message = "Invalid status")
    private Integer status = 1;

    /**
     * Validates deploy-type-related config legality.
     */
    public void validateScriptCommands() {
        if ("custom_script".equals(deployType)
                && (scriptCommands == null || scriptCommands.trim().isEmpty())) {
            throw new IllegalArgumentException("custom_script deploy type requires a command sequence");
        }
        if ("docker_compose".equals(deployType)
                && (deployDir == null || deployDir.isBlank())) {
            throw new IllegalArgumentException("docker_compose deploy type requires a deploy directory");
        }
    }

    /**
     * Built-in variable names (service variables must not override them).
     */
    private static final java.util.Set<String> BUILTIN_VARS =
            java.util.Set.of("DEPLOY_TAG", "PROFILE", "SERVICE_NAME");

    /**
     * Validates variable legality (KEY uppercase whitelist, VALUE without line breaks or
     * injection characters, must not override built-ins).
     */
    public void validateVariables() {
        if (variables == null || variables.isEmpty()) {
            return;
        }
        for (java.util.Map.Entry<String, String> entry : variables.entrySet()) {
            String key = entry.getKey();
            if (key == null || !key.matches("^[A-Z][A-Z0-9_]*$") || key.length() > 64) {
                throw new IllegalArgumentException("Variable name allows only uppercase letters/digits/underscore and must start with a letter (max 64): " + key);
            }
            if (BUILTIN_VARS.contains(key)) {
                throw new IllegalArgumentException("Built-in variables must not be overridden: " + key);
            }
            String value = entry.getValue();
            if (value == null || value.isBlank()) {
                throw new IllegalArgumentException("Variable " + key + " must not have an empty value");
            }
            if (value.length() > 500 || !value.matches("^[A-Za-z0-9._\\-/:@+,=~%]+$")) {
                throw new IllegalArgumentException("Variable " + key + " has an invalid value (only alphanumerics and ._-/:@+,=~% are allowed; no spaces or line breaks)");
            }
        }
    }

    /**
     * Validates deploy file definitions (relative paths without traversal, non-empty
     * content, permission only 644/755).
     */
    public void validateDeployFiles() {
        if (deployFiles == null || deployFiles.isEmpty()) {
            return;
        }
        java.util.Set<String> paths = new java.util.HashSet<>();
        for (DeployFileDef file : deployFiles) {
            if (file == null) {
                throw new IllegalArgumentException("Deploy file definition must not be null");
            }
            file.validate();
            String path = file.getPath().trim();
            if (!paths.add(path)) {
                throw new IllegalArgumentException("Duplicate deploy file path: " + path);
            }
        }
    }

    /**
     * Validates the scheduled build config (cron is required when enabled; expression
     * validity is checked by the service layer).
     */
    public void validateCron() {
        if (cronEnabled == null || cronEnabled != 1) {
            return;
        }
        if (cronExpression == null || cronExpression.isBlank()) {
            throw new IllegalArgumentException("A cron expression is required when scheduled builds are enabled");
        }
    }

}
