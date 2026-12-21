package com.mgdaas.whartonto.ai.agent.tool;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

public final class ModelingChanges {
    private ModelingChanges() {
    }

    public static Map<String, Object> change(
            String type,
            String entityId,
            String entityName,
            Object before,
            Object after,
            String summary
    ) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("id", changeId(type, entityId));
        change.put("type", type);
        change.put("entityId", entityId);
        change.put("entityName", entityName);
        change.put("before", before);
        change.put("after", after);
        change.put("summary", summary);
        return change;
    }

    public static String changeId(String type, String entityId) {
        return switch (type) {
            case "object.update" -> "change-object-update-" + entityId;
            case "object.delete" -> "change-delete-" + entityId;
            case "property.create" -> "change-property-" + entityId;
            case "property.update" -> "change-property-update-" + entityId;
            case "property.delete" -> "change-property-delete-" + entityId;
            case "link.update" -> "change-link-update-" + entityId;
            case "link.delete" -> "change-link-delete-" + entityId;
            case "layout.update" -> "change-layout-" + entityId;
            default -> "change-" + entityId;
        };
    }

    public static String deterministicEntityId(
            String toolName,
            String type,
            int invocationIndex,
            Map<String, Object> normalizedArguments
    ) {
        String seed = "ai-tool:%s:%s:%d:%s".formatted(
                toolName,
                type,
                invocationIndex,
                ModelingValues.canonical(normalizedArguments)
        );
        return UUID.nameUUIDFromBytes(seed.getBytes(StandardCharsets.UTF_8)).toString();
    }
}
