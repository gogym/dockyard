package com.dockyard.server.common;

/**
 * Common text handling.
 */
public final class Strings {

    /**
     * Maximum characters a failure reason may carry (error_msg column is VARCHAR(1024)).
     * Modules used to truncate at 500 on their own, cutting long stacks and multi-line
     * command errors in half even though the tail carries the most useful information;
     * truncation now follows the column width uniformly.
     */
    public static final int ERROR_MSG_MAX = 1000;

    private Strings() {
    }

    /**
     * Truncates overlong text; returns null as-is.
     */
    public static String truncate(String value, int max) {
        if (value == null || value.length() <= max) {
            return value;
        }
        return value.substring(0, max);
    }
}
