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

    /**
     * Outbound proxy address, credentials optional ({@code http://user:pass@host:3128}).
     * <p>
     * Exposed as a constant because the save-time {@code @Pattern} on {@code gitProxy} and the runtime check
     * done before the value is interpolated into a git command have to be the same rule: when the two drift,
     * a proxy the UI happily accepts breaks the build with an error the user cannot fix from the page.
     * <p>
     * The character set is a closed allow-list rather than "everything except {@code @}", because the value
     * lands inside a quoted shell argument: quotes, whitespace and {@code ; | & $ ` ( ) < > \\ ! *}
     * are refused, and so is {@code %} (cmd expands {@code %VAR%} even inside double quotes).
     * A proxy whose password uses those characters must be re-issued without them.
     */
    public static final String PROXY_URL_REGEX =
            "^(?:|https?://(?:[A-Za-z0-9._~+=:-]+@)?[A-Za-z0-9._\\-]+(?::\\d{1,5})?/?)$";

    private static final Pattern SAFE_PROXY_URL = Pattern.compile(PROXY_URL_REGEX);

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
     * Validates an outbound proxy address (may carry credentials; see {@link #PROXY_URL_REGEX}). The
     * rejected value is reported masked - the point of this field is a password, so echoing it raw into a
     * failure message would put it in the task log and the application log.
     */
    public static void validateProxyUrl(String proxy, String fieldName) {
        if (proxy == null || proxy.isBlank()) {
            return;
        }
        if (!SAFE_PROXY_URL.matcher(proxy).matches()) {
            throw new IllegalArgumentException(fieldName + " is invalid (expected http://[user:pass@]host:port, "
                    + "without spaces, quotes or shell metacharacters): " + CommandLogMask.mask(proxy));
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
