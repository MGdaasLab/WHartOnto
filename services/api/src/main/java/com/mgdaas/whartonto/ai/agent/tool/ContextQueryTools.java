package com.mgdaas.whartonto.ai.agent.tool;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.TARGET_NOT_FOUND;

public class ContextQueryTools {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    private final ModelingToolContext ctx;

    public ContextQueryTools(ModelingToolContext ctx) {
        this.ctx = ctx;
    }

    @Tool(name = "list_object_types", description = "List ontology object type summaries from the effective context.")
    public String listObjectTypes() {
        return toJson(ctx.objectTypes().stream()
                .map(entity -> summary(entity, "id", "code", "name"))
                .toList());
    }

    @Tool(name = "get_object_type", description = "Get one ontology object type and its properties.")
    public String getObjectType(
            @ToolParam(name = "object", description = "Object type id, name, or code") String object
    ) {
        return ctx.resolveObjectType(object)
                .map(target -> {
                    String objectTypeId = ModelingValues.text(target.get("id"));
                    Map<String, Object> result = new LinkedHashMap<>(target);
                    result.put("properties", ctx.properties().stream()
                            .filter(property -> objectTypeId.equals(ModelingValues.text(property.get("objectTypeId"))))
                            .toList());
                    return toJson(result);
                })
                .orElseGet(() -> ToolResults.failed(TARGET_NOT_FOUND, "Object type not found"));
    }

    @Tool(name = "list_link_types", description = "List ontology link type summaries from the effective context.")
    public String listLinkTypes() {
        return toJson(ctx.linkTypes().stream()
                .map(entity -> summary(
                        entity,
                        "id",
                        "code",
                        "name",
                        "sourceObjectTypeId",
                        "targetObjectTypeId",
                        "cardinality"
                ))
                .toList());
    }

    private Map<String, Object> summary(Map<String, Object> entity, String... keys) {
        Map<String, Object> result = new LinkedHashMap<>();
        for (String key : keys) {
            result.put(key, entity.get(key));
        }
        return result;
    }

    private String toJson(Object value) {
        try {
            return OBJECT_MAPPER.writeValueAsString(value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to serialize context query result", exception);
        }
    }
}
