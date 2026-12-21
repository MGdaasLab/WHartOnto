package com.mgdaas.whartonto.ai.agent.tool;

import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Consumer;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.nullableText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.text;

public class ModelingToolContext {
    private final String projectId;
    private final List<Map<String, Object>> baseObjectTypes;
    private final List<Map<String, Object>> baseProperties;
    private final List<Map<String, Object>> baseLinkTypes;
    private final List<Map<String, Object>> workingChanges;
    private final List<AiToolEvent> events = new ArrayList<>();
    private final String layoutJson;
    private Consumer<AiToolEvent> toolEventListener = event -> {
    };
    private int invocationCounter = 0;

    public ModelingToolContext(AiModelingContext context) {
        AiModelingContext safe = context == null ? AiModelingContext.empty() : context;
        this.projectId = safe.projectId();
        this.baseObjectTypes = copyList(safe.objectTypes());
        this.baseProperties = copyList(safe.properties());
        this.baseLinkTypes = copyList(safe.linkTypes());
        this.workingChanges = new ArrayList<>(copyList(safe.workingChanges()));
        this.layoutJson = safe.layoutJson();
    }

    public String projectId() {
        return projectId;
    }

    public String layoutJson() {
        return layoutJson;
    }

    public void setToolEventListener(Consumer<AiToolEvent> listener) {
        this.toolEventListener = listener == null ? event -> {
        } : listener;
    }

    public int nextInvocationIndex() {
        return ++invocationCounter;
    }

    public void record(AiToolEvent event) {
        events.add(event);
        if (event.status() == AiToolStatus.APPLIED && !event.change().isEmpty()) {
            workingChanges.add(event.change());
        }
        toolEventListener.accept(event);
    }

    public List<AiToolEvent> events() {
        return List.copyOf(events);
    }

    public List<Map<String, Object>> workingChanges() {
        return copyList(workingChanges);
    }

    public List<Map<String, Object>> objectTypes() {
        return effectiveEntities(baseObjectTypes, "object");
    }

    public List<Map<String, Object>> properties() {
        return effectiveEntities(baseProperties, "property");
    }

    public List<Map<String, Object>> linkTypes() {
        return effectiveEntities(baseLinkTypes, "link");
    }

    public Optional<Map<String, Object>> resolveObjectType(String ref) {
        return resolve(objectTypes(), ref);
    }

    public Optional<Map<String, Object>> resolveLinkType(String ref) {
        return resolve(linkTypes(), ref);
    }

    public Optional<Map<String, Object>> resolveProperty(String objectTypeId, String ref) {
        return properties().stream()
                .filter(property -> objectTypeId == null || objectTypeId.isBlank()
                        || matches(objectTypeId, property.get("objectTypeId")))
                .filter(property -> matches(ref, property.get("id"))
                        || matches(ref, property.get("name"))
                        || matches(ref, property.get("code")))
                .findFirst();
    }

    public boolean hasObjectCode(String code) {
        return hasCode(objectTypes(), code);
    }

    public boolean hasLinkCode(String code) {
        return hasCode(linkTypes(), code);
    }

    public boolean hasPropertyCode(String objectTypeId, String code) {
        return properties().stream()
                .anyMatch(property -> matches(code, property.get("code"))
                        && (objectTypeId == null || objectTypeId.isBlank()
                        || matches(objectTypeId, property.get("objectTypeId"))));
    }

    private List<Map<String, Object>> effectiveEntities(List<Map<String, Object>> base, String kind) {
        List<Map<String, Object>> entities = copyList(base);
        for (Map<String, Object> change : workingChanges) {
            String type = text(change.get("type"));
            if (!type.startsWith(kind + ".")) {
                continue;
            }
            String entityId = text(change.get("entityId"));
            if (type.endsWith(".create")) {
                asMap(change.get("after")).ifPresent(after -> entities.add(new LinkedHashMap<>(after)));
            } else if (type.endsWith(".update")) {
                asMap(change.get("after")).ifPresent(after -> entities.replaceAll(entity ->
                        matches(entityId, entity.get("id")) ? merged(entity, after) : entity));
            } else if (type.endsWith(".delete")) {
                entities.removeIf(entity -> matches(entityId, entity.get("id")));
            }
        }
        return entities;
    }

    private Map<String, Object> merged(Map<String, Object> entity, Map<String, Object> after) {
        Map<String, Object> merged = new LinkedHashMap<>(entity);
        merged.putAll(after);
        return merged;
    }

    private Optional<Map<String, Object>> resolve(List<Map<String, Object>> entities, String ref) {
        String target = nullableText(ref);
        if (target == null) {
            return Optional.empty();
        }
        return entities.stream()
                .filter(entity -> matches(target, entity.get("id"))
                        || matches(target, entity.get("name"))
                        || matches(target, entity.get("code")))
                .findFirst();
    }

    private boolean hasCode(List<Map<String, Object>> entities, String code) {
        return entities.stream().anyMatch(entity -> matches(code, entity.get("code")));
    }

    private boolean matches(String expected, Object actual) {
        String value = nullableText(actual);
        return value != null && value.equals(expected);
    }

    private Optional<Map<String, Object>> asMap(Object value) {
        if (!(value instanceof Map<?, ?> rawMap)) {
            return Optional.empty();
        }
        Map<String, Object> map = new LinkedHashMap<>();
        rawMap.forEach((key, mapValue) -> map.put(String.valueOf(key), mapValue));
        return Optional.of(map);
    }

    private List<Map<String, Object>> copyList(List<Map<String, Object>> values) {
        if (values == null || values.isEmpty()) {
            return new ArrayList<>();
        }
        List<Map<String, Object>> copy = new ArrayList<>();
        values.forEach(value -> copy.add(new LinkedHashMap<>(value)));
        return copy;
    }
}
