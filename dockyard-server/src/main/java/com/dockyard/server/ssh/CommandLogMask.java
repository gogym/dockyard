package com.dockyard.server.ssh;

import java.util.regex.Pattern;

/**
 * Credential masking before commands are written to logs.
 * <p>
 * The executor records the raw command handed to the shell; the "display version" computed at
 * the step layer does not reach here. Git tokens are embedded in the userinfo section of https
 * URLs and would leak through application logs (including the parts shipped to third-party log
 * platforms) unless masked.
 */
public final class CommandLogMask {

    /** scheme://userinfo@ - the userinfo section of a URL (no /, whitespace or quotes) */
    private static final Pattern URL_USERINFO = Pattern.compile("://[^/@\\s'\"]+@");

    /** Long secret arguments: --password xxx / --password=xxx / --token xxx / --secret xxx (short -p is a docker port flag and must not be touched) */
    private static final Pattern SECRET_ARG = Pattern.compile(
            "(?i)(--(?:password|passwd|token|secret))([=\s])(\"?)(\\S+)\\3");

    private CommandLogMask() {
    }

    public static String mask(String command) {
        if (command == null) {
            return null;
        }
        String masked = URL_USERINFO.matcher(command).replaceAll("://****@");
        return SECRET_ARG.matcher(masked).replaceAll("$1$2****");
    }
}
