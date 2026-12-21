package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.ModelingPrompts;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ModelingPromptsTests {
    private final ModelingPrompts prompts = new ModelingPrompts(new ObjectMapper());

    @Test
    void rendersSystemPromptWithOntologyContext() {
        AiModelingContext context = new AiModelingContext(
                "p1",
                List.of(Map.of("id", "obj-1", "name", "Customer", "code", "customer")),
                List.of(Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name")),
                List.of(),
                List.of(),
                "{\"nodes\":[]}"
        );

        String prompt = prompts.systemPrompt(context);

        assertThat(prompt).contains("WhartOnto");
        assertThat(prompt).contains("\"projectId\":\"p1\"");
        assertThat(prompt).contains("\"objectTypes\"");
        assertThat(prompt).contains("\"layoutJson\":\"{\\\"nodes\\\":[]}\"");
        assertThat(prompt).doesNotContain("{{ontology_context}}");
    }

    @Test
    void rendersCanonicalToolValuesAndRetryGuidance() {
        String prompt = prompts.systemPrompt(AiModelingContext.empty());

        assertThat(prompt).contains(
                "Property dataType values: string, number, boolean, date, datetime, enum, reference, json"
        );
        assertThat(prompt).contains(
                "Link cardinality values: ONE_TO_ONE, ONE_TO_MANY, MANY_TO_ONE, MANY_TO_MANY"
        );
        assertThat(prompt).contains("add_property(primaryKey=true)");
        assertThat(prompt).contains("set_primary_key", "clear_primary_key");
        assertThat(prompt).contains("selected property must belong to the object");
        assertThat(prompt).contains("correct the invalid value and retry");
        assertThat(prompt).doesNotContain("{{data_types}}", "{{cardinalities}}", "{{ontology_context}}");
    }

    @Test
    void compactPromptSummarizesLargeOntology() {
        AiModelingContext context = new AiModelingContext(
                "p1",
                objectTypes(31),
                List.of(Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name", "dataType", "TEXT")),
                List.of(Map.of("id", "link-1", "name", "Owns", "code", "owns")),
                List.of(Map.of("type", "object.update", "entityId", "obj-1"))
        );

        String prompt = prompts.systemPrompt(context, true);

        assertThat(prompt).contains("\"objectTypeSummaries\"");
        assertThat(prompt).contains("\"objectTypeCount\":31");
        assertThat(prompt).contains("\"propertyCount\":1");
        assertThat(prompt).contains("\"linkTypeCount\":1");
        assertThat(prompt).contains("\"workingChanges\"");
        assertThat(prompt).doesNotContain("\"dataType\"");
    }

    @Test
    void compactPromptKeepsFullContextAtThreshold() {
        AiModelingContext context = new AiModelingContext(
                "p1",
                objectTypes(30),
                List.of(Map.of("id", "prop-1", "objectTypeId", "obj-1", "name", "Name", "code", "name", "dataType", "TEXT")),
                List.of(),
                List.of()
        );

        String prompt = prompts.systemPrompt(context, true);

        assertThat(prompt).contains("\"objectTypes\"");
        assertThat(prompt).contains("\"properties\"");
        assertThat(prompt).contains("\"dataType\":\"TEXT\"");
        assertThat(prompt).doesNotContain("\"objectTypeSummaries\"");
    }

    private List<Map<String, Object>> objectTypes(int count) {
        return java.util.stream.IntStream.rangeClosed(1, count)
                .mapToObj(index -> Map.<String, Object>of(
                        "id", "obj-" + index,
                        "name", "Object " + index,
                        "code", "object_" + index
                ))
                .toList();
    }
}
