package com.dockyard.server.module.deploy.step;

import java.util.List;
import java.util.Map;

/**
 * Step config read wrapper (type-safe access to PipelineStepDef.config)
 */
public record StepConfig(Map<String, Object> map) {

    public static StepConfig of(Map<String, Object> map) {
        return new StepConfig(map == null ? Map.of() : map);
    }

    /**
     * String value (null returns null; non-string converts via String.valueOf)
     */
    public String str(String key) {
        Object value = map.get(key);
        return value == null ? null : String.valueOf(value);
    }

    /**
     * String value; a blank string is treated as null
     */
    public String strOrNull(String key) {
        String value = str(key);
        return value == null || value.isBlank() ? null : value.trim();
    }

    /**
     * Integer value; returns the default when absent/unparseable
     */
    public Integer intVal(String key, Integer defaultValue) {
        Object value = map.get(key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String s && !s.isBlank()) {
            try {
                return Integer.valueOf(s.trim());
            } catch (NumberFormatException ignored) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    /**
     * Boolean value (accepts string "true"/"1"); returns the default when absent
     */
    public boolean bool(String key, boolean defaultValue) {
        Object value = map.get(key);
        if (value instanceof Boolean b) {
            return b;
        }
        if (value instanceof String s && !s.isBlank()) {
            return "true".equalsIgnoreCase(s.trim()) || "1".equals(s.trim());
        }
        return defaultValue;
    }

    /**
     * String list (commands of the script step)
     */
    public List<String> strList(String key) {
        if (map.get(key) instanceof List<?> list) {
            return list.stream().map(String::valueOf).toList();
        }
        return List.of();
    }
}
