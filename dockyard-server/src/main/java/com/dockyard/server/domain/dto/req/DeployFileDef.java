package com.dockyard.server.domain.dto.req;

import lombok.Data;

import java.io.Serializable;

/**
 * Service deploy file definition (persisted with the service config; delivered to the target
 * server by the deploy_files step at deploy time).
 * <p>
 * Typical uses: docker-compose.yml, .env, deploy scripts, etc., replacing manual copying of
 * the deploy directory; path is relative to the deploy directory (absolute paths and ../
 * traversal forbidden), content is the full file body.
 */
@Data
public class DeployFileDef implements Serializable {

    private static final long serialVersionUID = 1L;

    /**
     * Path relative to the deploy directory, e.g. docker-compose.yml, conf/app.conf.
     */
    private String path;

    /**
     * File content (verbatim, UTF-8).
     */
    private String content;

    /**
     * Permission mode: 644 regular file (default), 755 executable script.
     */
    private String mode;

    /**
     * Path legality validation: non-empty, relative, no ../ traversal, safe characters only,
     * max 255.
     */
    public void validate() {
        if (path == null || path.isBlank()) {
            throw new IllegalArgumentException("Deploy file path must not be empty");
        }
        String value = path.trim();
        if (value.length() > 255) {
            throw new IllegalArgumentException("Deploy file path must be at most 255 characters: " + value);
        }
        if (value.startsWith("/") || value.matches("^[a-zA-Z]:.*")) {
            throw new IllegalArgumentException("Deploy file path must be relative: " + value);
        }
        if (value.contains("..")) {
            throw new IllegalArgumentException("Deploy file path must not contain ..: " + value);
        }
        if (!value.matches("^[A-Za-z0-9._/\\-]+$")) {
            throw new IllegalArgumentException("Deploy file path allows only letters, digits, dot, underscore, hyphen and slash: " + value);
        }
        if (content == null) {
            throw new IllegalArgumentException("Deploy file content must not be empty: " + value);
        }
        if (content.length() > 200_000) {
            throw new IllegalArgumentException("Deploy file content is too long (limit 200000 characters): " + value);
        }
        if (mode != null && !mode.isBlank() && !"644".equals(mode) && !"755".equals(mode)) {
            throw new IllegalArgumentException("Deploy file permission supports only 644 or 755: " + mode);
        }
    }

    /**
     * Effective file permission (defaults to 644 when unset).
     */
    public String effectiveMode() {
        return mode == null || mode.isBlank() ? "644" : mode;
    }
}
