package com.mgdaas.whartonto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.tool.ContextQueryTools;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ContextQueryToolsTests {
    private static final TypeReference<List<Map<String, Object>>> LIST_TYPE = new TypeReference<>() {
    };

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Test
    void listObjectTypesIncludesEffectiveWorkingChanges() throws Exception {
        ModelingToolContext ctx = new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(),
                List.of(),
                List.of()
        ));
        new ObjectTypeTools(ctx).createObjectType("Order", "order", null);

        List<Map<String, Object>> result = objectMapper.readValue(
                new ContextQueryTools(ctx).listObjectTypes(),
                LIST_TYPE
        );

        assertThat(result).extracting(item -> item.get("code"))
                .containsExactly("customer", "order");
        assertThat(result.getFirst()).containsOnlyKeys("id", "code", "name");
    }

    @Test
    void getObjectTypeReturnsObjectAndProperties() throws Exception {
        ModelingToolContext ctx = new ModelingToolContext(new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(Map.of(
                        "id", "prop-1",
                        "objectTypeId", "obj-1",
                        "name", "Email",
                        "code", "email",
                        "dataType", "TEXT"
                )),
                List.of(),
                List.of()
        ));

        Map<String, Object> result = objectMapper.readValue(
                new ContextQueryTools(ctx).getObjectType("customer"),
                new TypeReference<>() {
                }
        );

        assertThat(result).containsEntry("id", "obj-1");
        assertThat((List<?>) result.get("properties")).hasSize(1);
        assertThat(result.toString()).contains("Email", "dataType");
    }

    @Test
    void getObjectTypeReturnsFailureForUnknownReference() throws Exception {
        ModelingToolContext ctx = new ModelingToolContext(AiModelingContext.empty());

        Map<String, Object> result = objectMapper.readValue(
                new ContextQueryTools(ctx).getObjectType("missing"),
                new TypeReference<>() {
                }
        );

        assertThat(result).containsEntry("status", "failed");
        assertThat(result).containsEntry("errorCode", "AI_TOOL_TARGET_NOT_FOUND");
    }
}
