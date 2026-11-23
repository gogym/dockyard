package com.dockyard.server.module.deploy.step;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.dockyard.server.ssh.CommandValidator;
import com.dockyard.server.domain.dto.req.PipelineStepDef;

import java.util.Map;

/**
 * Step config variable resolution and safety validation utility
 * <p>
 * All step config fields support placeholders: built-in {@code ${DEPLOY_TAG}} {@code ${PROFILE}}
 * {@code ${SERVICE_NAME}} plus service-level custom variables (t_deploy_service.variables,
 * overriding built-in names is not allowed); built-in variable values must be plain tokens while
 * custom variable values may contain path/repository-URL characters (both forbid spaces and shell
 * metacharacters); sensitive fields (token/password) are stored encrypted with the {@code enc:} prefix
 */
public final class StepVariableResolver {

    /** Ciphertext prefix (encrypted by CredentialCipher on save) */
    public static final String ENC_PREFIX = "enc:";

    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private StepVariableResolver() {
    }

    /**
     * Replaces placeholders in config values (built-ins first; all replacement values are validated safe)
     */
    public static String resolve(String raw, StepContext ctx) {
        if (raw == null || !raw.contains("$")) {
            return raw;
        }
        String result = raw;
        if (result.contains("${DEPLOY_TAG}")) {
            result = result.replace("${DEPLOY_TAG}", checkedVar(ctx.tag(), "DEPLOY_TAG"));
        }
        if (result.contains("${PROFILE}")) {
            result = result.replace("${PROFILE}", checkedVar(ctx.profile(), "PROFILE"));
        }
        if (result.contains("${SERVICE_NAME}")) {
            result = result.replace("${SERVICE_NAME}",
                    checkedVar(ctx.service().getName(), "SERVICE_NAME"));
        }
        return resolveServiceVariables(result, ctx.service().getVariables());
    }

    /**
     * Service-level variable replacement (keys must not shadow built-in names - blocked at save; skipped here as a backstop)
     */
    private static String resolveServiceVariables(String raw, String variablesJson) {
        if (variablesJson == null || variablesJson.isBlank() || !raw.contains("${")) {
            return raw;
        }
        Map<String, String> variables;
        try {
            variables = OBJECT_MAPPER.readValue(variablesJson, new TypeReference<Map<String, String>>() { });
        } catch (Exception e) {
            throw new IllegalStateException("Failed to parse service variable group; re-save the service config", e);
        }
        String result = raw;
        for (Map.Entry<String, String> entry : variables.entrySet()) {
            String placeholder = "${" + entry.getKey() + "}";
            if (result.contains(placeholder)) {
                result = result.replace(placeholder, checkedServiceVar(entry.getValue(), entry.getKey()));
            }
        }
        return result;
    }

    /**
     * Built-in variables (tag/profile/service name): values must be plain tokens
     */
    private static String checkedVar(String value, String name) {
        if (value == null) {
            return "";
        }
        return CommandValidator.checkedToken(value, "variable " + name);
    }

    /**
     * Service-level custom variables: path/repository-URL characters allowed (consistent with save-time validation), spaces and shell metacharacters still forbidden
     */
    private static String checkedServiceVar(String value, String name) {
        if (value == null) {
            return "";
        }
        return CommandValidator.checkedVariableValue(value, "variable " + name);
    }

    /**
     * Decrypts sensitive fields ({@code enc:} ciphertext → plain; plain values returned as-is for legacy config compatibility)
     */
    public static String decryptSecret(String value, com.dockyard.server.ssh.CredentialCipher cipher) {
        if (value == null || !value.startsWith(ENC_PREFIX)) {
            return value;
        }
        String plain = cipher.decrypt(value.substring(ENC_PREFIX.length()));
        if (plain == null) {
            throw new IllegalArgumentException("Failed to decrypt the sensitive credential; re-enter it");
        }
        return plain;
    }

    /**
     * Validates a git repository URL (https/git/ssh protocol or git@host:path form)
     */
    public static void validateGitUrl(String url, String fieldName) {
        if (url == null || url.isBlank()) {
            throw new IllegalArgumentException(fieldName + " cannot be empty");
        }
        boolean httpLike = url.matches("^(https?|git|ssh)://[A-Za-z0-9._:/@\\-~%]+$");
        boolean scpLike = url.matches("^git@[A-Za-z0-9._\\-]+:[A-Za-z0-9._/\\-]+$");
        if (!httpLike && !scpLike) {
            throw new IllegalArgumentException(fieldName + " is invalid (must be an https/git/ssh URL): " + url);
        }
    }

    /**
     * Validates a docker image name (registry/name:tag)
     */
    public static void validateImageName(String image, String fieldName) {
        if (image == null || !image.matches("^[a-zA-Z0-9._\\-/:]+$")) {
            throw new IllegalArgumentException(fieldName + " is invalid: " + image);
        }
    }

    /**
     * Validates a Dockerfile relative path
     */
    public static void validateRelativePath(String path, String fieldName) {
        if (path == null || path.isBlank()) {
            return;
        }
        if (!path.matches("^[A-Za-z0-9._\\-/]+$") || path.startsWith("/")) {
            throw new IllegalArgumentException(fieldName + " is invalid (must be a relative path): " + path);
        }
    }

    /**
     * Log masking: hides the token plain text in the URL
     */
    public static String maskToken(String url, String secret) {
        if (url == null || secret == null || secret.isBlank() || !url.contains(secret)) {
            return url;
        }
        return url.replace(secret, "****");
    }

    /**
     * Embeds a token into an https URL (https://host/path → https://token@host/path)
     */
    public static String embedToken(String url, String token) {
        if (token == null || token.isBlank()) {
            return url;
        }
        int schemeEnd = url.indexOf("://");
        if (schemeEnd < 0) {
            return url;
        }
        return url.substring(0, schemeEnd + 3) + token + "@" + url.substring(schemeEnd + 3);
    }

    /**
     * Validates a step definition (pass-through of PipelineStepDef.validate for reuse inside step implementations)
     */
    public static void validate(PipelineStepDef step) {
        step.validate();
    }
}
