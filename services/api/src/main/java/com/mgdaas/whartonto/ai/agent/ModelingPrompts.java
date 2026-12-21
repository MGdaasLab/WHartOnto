package com.mgdaas.whartonto.ai.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

@Component
public class ModelingPrompts {
    private static final String SYSTEM_PROMPT_PATH = "prompts/modeling-system.md";
    private static final int COMPACT_THRESHOLD = 30;

    private final ObjectMapper objectMapper;
    private final String systemTemplate;

    public ModelingPrompts(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
        this.systemTemplate = loadTemplate(SYSTEM_PROMPT_PATH);
    }

    public String systemPrompt(AiModelingContext context) {
        return systemPrompt(context, false);
    }

    public String systemPrompt(AiModelingContext context, boolean compact) {
        AiModelingContext safe = context == null ? AiModelingContext.empty() : context;
        Map<String, Object> ontologyContext = compact && safe.objectTypes().size() > COMPACT_THRESHOLD
                ? compactContext(safe)
                : fullContext(safe);
        try {
            return systemTemplate
                    .replace("{{data_types}}", ModelingValueConstraints.DATA_TYPE_VALUES)
                    .replace("{{cardinalities}}", ModelingValueConstraints.CARDINALITY_VALUES)
                    .replace("{{ontology_context}}", objectMapper.writeValueAsString(ontologyContext));
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Failed to render ontology context", exception);
        }
    }

    private Map<String, Object> fullContext(AiModelingContext safe) {
        Map<String, Object> ontologyContext = new LinkedHashMap<>();
        ontologyContext.put("projectId", safe.projectId());
        ontologyContext.put("objectTypes", safe.objectTypes());
        ontologyContext.put("properties", safe.properties());
        ontologyContext.put("linkTypes", safe.linkTypes());
        ontologyContext.put("workingChanges", safe.workingChanges());
        ontologyContext.put("layoutJson", safe.layoutJson());
        return ontologyContext;
    }

    private Map<String, Object> compactContext(AiModelingContext safe) {
        Map<String, Object> ontologyContext = new LinkedHashMap<>();
        ontologyContext.put("projectId", safe.projectId());
        ontologyContext.put("objectTypeSummaries", safe.objectTypes().stream()
                .map(this::objectSummary)
                .toList());
        ontologyContext.put("objectTypeCount", safe.objectTypes().size());
        ontologyContext.put("propertyCount", safe.properties().size());
        ontologyContext.put("linkTypeCount", safe.linkTypes().size());
        ontologyContext.put("workingChanges", safe.workingChanges());
        ontologyContext.put("layoutJson", safe.layoutJson());
        return ontologyContext;
    }

    private Map<String, Object> objectSummary(Map<String, Object> objectType) {
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("id", objectType.get("id"));
        summary.put("code", objectType.get("code"));
        summary.put("name", objectType.get("name"));
        return summary;
    }

    private String loadTemplate(String path) {
        try {
            return new ClassPathResource(path).getContentAsString(StandardCharsets.UTF_8);
        } catch (IOException exception) {
            throw new IllegalStateException("Failed to load prompt template: " + path, exception);
        }
    }
}
