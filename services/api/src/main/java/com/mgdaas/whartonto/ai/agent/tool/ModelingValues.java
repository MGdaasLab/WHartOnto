package com.mgdaas.whartonto.ai.agent.tool;

import java.util.Comparator;
import java.util.Map;

public final class ModelingValues {
    private ModelingValues() {
    }

    public static String text(Object value) {
        return defaultText(value, "");
    }

    public static String nullableText(Object value) {
        if (value == null) {
            return null;
        }
        String text = String.valueOf(value).trim();
        return text.isEmpty() ? null : text;
    }

    public static String defaultText(Object value, String defaultValue) {
        String text = nullableText(value);
        return text == null ? defaultValue : text;
    }

    public static boolean booleanValue(Object value) {
        if (value instanceof Boolean booleanValue) {
            return booleanValue;
        }
        if (value instanceof String stringValue) {
            return Boolean.parseBoolean(stringValue);
        }
        return false;
    }

    public static int intValue(Object value, int defaultValue) {
        if (value instanceof Number number) {
            return number.intValue();
        }
        if (value instanceof String stringValue && !stringValue.isBlank()) {
            try {
                return Integer.parseInt(stringValue);
            } catch (NumberFormatException exception) {
                return defaultValue;
            }
        }
        return defaultValue;
    }

    public static void putIfPresent(Map<String, Object> values, String key, String value) {
        if (value != null) {
            values.put(key, value);
        }
    }

    public static String canonical(Object value) {
        if (value instanceof Map<?, ?> map) {
            StringBuilder builder = new StringBuilder("{");
            map.entrySet().stream()
                    .sorted(Comparator.comparing(entry -> String.valueOf(entry.getKey())))
                    .forEach(entry -> builder.append(String.valueOf(entry.getKey()))
                            .append("=")
                            .append(canonical(entry.getValue()))
                            .append(";"));
            return builder.append("}").toString();
        }
        if (value instanceof Iterable<?> iterable) {
            StringBuilder builder = new StringBuilder("[");
            for (Object item : iterable) {
                builder.append(canonical(item)).append(";");
            }
            return builder.append("]").toString();
        }
        return String.valueOf(value);
    }
}
