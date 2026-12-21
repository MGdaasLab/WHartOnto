package com.mgdaas.whartonto.ai.model;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public record AiModelingContext(
        String projectId,
        List<Map<String, Object>> objectTypes,
        List<Map<String, Object>> properties,
        List<Map<String, Object>> linkTypes,
        List<Map<String, Object>> workingChanges,
        String layoutJson
) {
    public AiModelingContext {
        objectTypes = immutableMapList(objectTypes);
        properties = immutableMapList(properties);
        linkTypes = immutableMapList(linkTypes);
        workingChanges = immutableMapList(workingChanges);
    }

    public AiModelingContext(
            String projectId,
            List<Map<String, Object>> objectTypes,
            List<Map<String, Object>> properties,
            List<Map<String, Object>> linkTypes,
            List<Map<String, Object>> workingChanges
    ) {
        this(projectId, objectTypes, properties, linkTypes, workingChanges, null);
    }

    public static AiModelingContext empty() {
        return new AiModelingContext("", List.of(), List.of(), List.of(), List.of(), null);
    }

    private static List<Map<String, Object>> immutableMapList(List<Map<String, Object>> values) {
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        return values.stream()
                .map(AiModelingContext::immutableMap)
                .toList();
    }

    private static Map<String, Object> immutableMap(Map<String, Object> value) {
        if (value == null || value.isEmpty()) {
            return Collections.emptyMap();
        }
        return Collections.unmodifiableMap(new LinkedHashMap<>(value));
    }
}
