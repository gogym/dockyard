package com.dockyard.server.common;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;

/**
 * Comma-separated string (CSV field) parsing utility.
 * <p>
 * Fields persisted as comma-separated strings (role permission codes, user role IDs, etc.)
 * are all parsed here, guaranteeing consistent null tolerance and a single parsing contract.
 */
public final class CsvUtils {

    /** Splits into a trimmed, non-empty element list; returns an empty list for null/blank input. */
    public static List<String> split(String csv) {
        if (csv == null || csv.isBlank()) {
            return new ArrayList<>();
        }
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toList());
    }

    /** Splits and parses into a Long list, ignoring fragments that fail to parse. */
    public static List<Long> splitToLongs(String csv) {
        return split(csv).stream()
                .map(s -> {
                    try {
                        return Long.parseLong(s);
                    } catch (NumberFormatException e) {
                        return null;
                    }
                })
                .filter(Objects::nonNull)
                .collect(Collectors.toList());
    }

    private CsvUtils() {
    }
}
