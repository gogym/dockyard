package com.dockyard.server.ssh;

import java.util.regex.Pattern;

/**
 * Whitelist validation for remote command arguments.
 * <p>
 * Every argument interpolated into a remote shell command must pass validation here to rule out
 * command injection.
 */
public final class CommandValidator {

    /** Service identifiers / image tags / profile: letters, digits, dot, underscore, dash */
    private static final Pattern SAFE_TOKEN = Pattern.compile("^[a-zA-Z0-9._-]+$");

    /** JVM options: letters, digits, space, dash, dot, equals, colon, comma, underscore, plus (e.g. -Xms1g -Xmx2g -XX:+UseG1GC) */
    private static final Pattern SAFE_JVM_OPTS = Pattern.compile("^[A-Za-z0-9 \\t\\-.=,:_+]+$");

    /** Deploy/workspace directories (Linux): must start with / and contain only path-safe characters */
    private static final Pattern SAFE_PATH = Pattern.compile("^/[a-zA-Z0-9 ._\\-/]+$");

    /** Deploy/workspace directories (Windows host): drive letter prefix, path-safe characters only */
    private static final Pattern SAFE_WIN_PATH = Pattern.compile("^[a-zA-Z]:[\\\\/][a-zA-Z0-9 ._/\\\\\\-]+$");

    /** Service-level variable values: common characters of paths/URLs/image names (consistent with the ServiceSaveReq save-time check); spaces, newlines and shell metacharacters are forbidden */
    private static final Pattern SAFE_VAR_VALUE = Pattern.compile("^[A-Za-z0-9._\\-/:@+,=~%]+$");

    /** Health check URLs: http/https prefix, URL-safe characters only */
    private static final Pattern SAFE_URL = Pattern.compile("^https?://[a-zA-Z0-9.:/_\\-]+$");

    private CommandValidator() {
    }

    /**
     * Validates ordinary tokens such as service identifiers, image tags and profiles.
     */
    public static void validateToken(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (!SAFE_TOKEN.matcher(value).matches()) {
            throw new IllegalArgumentException(fieldName + " contains illegal characters: " + value);
        }
    }

    /**
     * Validates JVM options.
     */
    public static void validateJvmOpts(String jvmOpts) {
        if (jvmOpts == null || jvmOpts.isBlank()) {
            return;
        }
        if (!SAFE_JVM_OPTS.matcher(jvmOpts).matches()) {
            throw new IllegalArgumentException("JVM options contain illegal characters");
        }
    }

    /**
     * Validates an absolute deploy/workspace directory path (Linux / prefix or Windows drive path).
     */
    public static void validateDeployDir(String deployDir) {
        if (deployDir == null
                || !(SAFE_PATH.matcher(deployDir).matches() || SAFE_WIN_PATH.matcher(deployDir).matches())) {
            throw new IllegalArgumentException("Invalid deploy directory path: " + deployDir);
        }
    }

    /**
     * Validates a health check URL.
     */
    public static void validateUrl(String url, String fieldName) {
        if (url == null || url.isBlank()) {
            return;
        }
        if (!SAFE_URL.matcher(url).matches()) {
            throw new IllegalArgumentException(fieldName + " is invalid: " + url);
        }
    }

    /**
     * Validates a service-level variable value (same rule as at save time): letters, digits and
     * ._-/:@+,=~% only; spaces, newlines and shell metacharacters are forbidden.
     */
    public static void validateVariableValue(String value, String fieldName) {
        if (value == null || value.isBlank()) {
            return;
        }
        if (value.length() > 500 || !SAFE_VAR_VALUE.matcher(value).matches()) {
            throw new IllegalArgumentException(
                    fieldName + " contains illegal characters (only letters, digits and ._-/:@+,=~% are allowed; spaces and newlines are forbidden): " + value);
        }
    }

    /**
     * Returns the value unchanged when valid, convenient for chained assembly.
     */
    public static String checkedToken(String value, String fieldName) {
        validateToken(value, fieldName);
        return value;
    }

    /**
     * Validates a service-level variable value and returns it unchanged.
     */
    public static String checkedVariableValue(String value, String fieldName) {
        validateVariableValue(value, fieldName);
        return value;
    }
}
