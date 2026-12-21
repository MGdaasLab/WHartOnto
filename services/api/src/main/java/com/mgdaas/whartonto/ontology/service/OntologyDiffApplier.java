package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.CanvasLayout;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Component
public class OntologyDiffApplier {
    private static final Logger LOGGER = LoggerFactory.getLogger(OntologyDiffApplier.class);

    private final OntologyMapper ontologyMapper;
    private final ObjectMapper objectMapper;
    private final AuditEventService auditEventService;
    private final OntologyDeleteGuard deleteGuard;

    public OntologyDiffApplier(
            OntologyMapper ontologyMapper,
            ObjectMapper objectMapper,
            AuditEventService auditEventService,
            OntologyDeleteGuard deleteGuard
    ) {
        this.ontologyMapper = ontologyMapper;
        this.objectMapper = objectMapper;
        this.auditEventService = auditEventService;
        this.deleteGuard = deleteGuard;
    }

    public void apply(UUID projectId, UUID actorId, String diffJson) {
        try {
            JsonNode root = readDiffTree(diffJson);
            JsonNode rawChanges = root.path("changes");
            if (!rawChanges.isArray()) {
                throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Diff changes must be an array");
            }
            List<JsonNode> changes = dedupeById(rawChanges);
            deleteGuard.validateChangesDeletes(projectId, changes, Set.of());
            Set<UUID> affectedObjectTypeIds = new LinkedHashSet<>();
            applyType(projectId, actorId, changes, "link.delete", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "property.delete", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "object.delete", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "object.create", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "object.update", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "property.create", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "property.update", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "link.create", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "link.update", affectedObjectTypeIds);
            applyType(projectId, actorId, changes, "layout.update", affectedObjectTypeIds);
            validatePrimaryKeys(projectId, affectedObjectTypeIds);
        } catch (AppException exception) {
            throw exception;
        } catch (Exception exception) {
            LOGGER.error("Failed to apply ontology diff for project {}", projectId, exception);
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Failed to apply ontology diff");
        }
    }

    // 分支聚合可能让同一 change id 跨 commit 重复出现（历史提案数据也可能已含重复），
    // 同 id 的 change 是同一份变更的演进版本，保留最后一次出现的内容。
    public static List<JsonNode> dedupeById(JsonNode changes) {
        Map<String, JsonNode> deduped = new LinkedHashMap<>();
        int index = 0;
        for (JsonNode change : changes) {
            String id = change.path("id").asText(null);
            String key = id == null || id.isBlank() ? "__no_id_" + index : id;
            deduped.put(key, change);
            index++;
        }
        return new ArrayList<>(deduped.values());
    }

    private JsonNode readDiffTree(String diffJson) throws Exception {
        JsonNode root = objectMapper.readTree(diffJson);
        return root.isTextual() ? objectMapper.readTree(root.asText()) : root;
    }

    private void applyType(UUID projectId, UUID actorId, List<JsonNode> changes, String type, Set<UUID> affectedObjectTypeIds) {
        changes.forEach(change -> {
            String changeType = text(change, "type");
            if (!isSupported(changeType)) {
                throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Unsupported diff type: " + changeType);
            }
            if (type.equals(changeType)) {
                applyChange(projectId, actorId, change, affectedObjectTypeIds);
            }
        });
    }

    private void applyChange(UUID projectId, UUID actorId, JsonNode change, Set<UUID> affectedObjectTypeIds) {
        String type = text(change, "type");
        switch (type) {
            case "object.create" -> {
                affectedObjectTypeIds.add(uuid(change.path("after").path("id").asText()));
                createObject(projectId, actorId, change.path("after"));
                recordAudit(projectId, actorId, "ONTOLOGY_OBJECT_TYPE_CREATED", "ontology_object_type", change);
            }
            case "object.update" -> {
                affectedObjectTypeIds.add(uuid(change.path("entityId").asText()));
                updateObject(projectId, actorId, change.path("entityId"), change.path("after"));
                recordAudit(projectId, actorId, "ONTOLOGY_OBJECT_TYPE_UPDATED", "ontology_object_type", change);
            }
            case "object.delete" -> {
                ontologyMapper.deleteObjectType(projectId, uuid(change.path("entityId").asText()));
                recordAudit(projectId, actorId, "ONTOLOGY_OBJECT_TYPE_DELETED", "ontology_object_type", change);
            }
            case "property.create" -> {
                affectedObjectTypeIds.add(uuid(change.path("after").path("objectTypeId").asText()));
                createProperty(projectId, change.path("after"));
                recordAudit(projectId, actorId, "ONTOLOGY_PROPERTY_CREATED", "ontology_property", change);
            }
            case "property.update" -> {
                addPropertyOwner(projectId, change, affectedObjectTypeIds);
                updateProperty(projectId, change.path("entityId"), change.path("after"));
                recordAudit(projectId, actorId, "ONTOLOGY_PROPERTY_UPDATED", "ontology_property", change);
            }
            case "property.delete" -> {
                addPropertyOwner(projectId, change, affectedObjectTypeIds);
                ontologyMapper.deleteProperty(projectId, uuid(change.path("entityId").asText()));
                recordAudit(projectId, actorId, "ONTOLOGY_PROPERTY_DELETED", "ontology_property", change);
            }
            case "link.create" -> {
                createLink(projectId, change.path("after"));
                recordAudit(projectId, actorId, "ONTOLOGY_LINK_TYPE_CREATED", "ontology_link_type", change);
            }
            case "link.update" -> {
                updateLink(projectId, change.path("entityId"), change.path("after"));
                recordAudit(projectId, actorId, "ONTOLOGY_LINK_TYPE_UPDATED", "ontology_link_type", change);
            }
            case "link.delete" -> {
                ontologyMapper.deleteLinkType(projectId, uuid(change.path("entityId").asText()));
                recordAudit(projectId, actorId, "ONTOLOGY_LINK_TYPE_DELETED", "ontology_link_type", change);
            }
            case "layout.update" -> {
                updateLayout(projectId, change.path("after").path("layoutJson").asText());
                recordAudit(projectId, actorId, "ONTOLOGY_CANVAS_LAYOUT_SAVED", "canvas_layout", change, projectId.toString());
            }
            default -> throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Unsupported diff type: " + type);
        }
    }

    private void recordAudit(UUID projectId, UUID actorId, String eventType, String resourceType, JsonNode change) {
        recordAudit(projectId, actorId, eventType, resourceType, change, change.path("entityId").asText(""));
    }

    private void recordAudit(UUID projectId, UUID actorId, String eventType, String resourceType, JsonNode change, String resourceId) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("type", change.path("type").asText(""));
        payload.put("entityName", change.path("entityName").asText(""));
        payload.put("summary", change.path("summary").asText(""));
        auditEventService.record(projectId, actorId, eventType, resourceType, resourceId, writePayload(payload));
    }

    private String writePayload(Map<String, Object> payload) {
        try {
            return objectMapper.writeValueAsString(payload);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private void createObject(UUID projectId, UUID actorId, JsonNode after) {
        LocalDateTime now = LocalDateTime.now();
        ontologyMapper.insertObjectType(new OntologyObjectType(
                uuid(after.path("id").asText()),
                projectId,
                text(after, "code"),
                text(after, "name"),
                nullableText(after, "description"),
                nullableText(after, "primaryKeyProperty"),
                "DRAFT",
                actorId,
                now,
                now
        ));
    }

    private void updateObject(UUID projectId, UUID actorId, JsonNode entityId, JsonNode after) {
        OntologyObjectType existing = ontologyMapper.findObjectType(projectId, uuid(entityId.asText()))
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        ontologyMapper.updateObjectType(new OntologyObjectType(
                existing.getId(),
                projectId,
                after.path("code").asText(existing.getCode()),
                after.path("name").asText(existing.getName()),
                after.path("description").asText(existing.getDescription()),
                nullableUpdateText(after, "primaryKeyProperty", existing.getPrimaryKeyProperty()),
                existing.getStatus(),
                actorId,
                existing.getCreatedAt(),
                LocalDateTime.now()
        ));
    }

    private void createProperty(UUID projectId, JsonNode after) {
        UUID objectTypeId = uuid(after.path("objectTypeId").asText());
        ontologyMapper.findObjectType(projectId, objectTypeId)
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        LocalDateTime now = LocalDateTime.now();
        ontologyMapper.insertProperty(new OntologyProperty(
                uuid(after.path("id").asText()),
                projectId,
                objectTypeId,
                text(after, "code"),
                text(after, "name"),
                text(after, "dataType").toLowerCase(java.util.Locale.ROOT),
                after.path("required").asBoolean(false),
                after.path("ruleJson").asText("{}"),
                nullableText(after, "sourceRef"),
                after.path("sortOrder").asInt(0),
                now,
                now
        ));
    }

    private void updateProperty(UUID projectId, JsonNode entityId, JsonNode after) {
        OntologyProperty existing = ontologyMapper.findProperty(projectId, uuid(entityId.asText()))
                .orElseThrow(() -> new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found"));
        ontologyMapper.updateProperty(new OntologyProperty(
                existing.getId(),
                projectId,
                existing.getObjectTypeId(),
                after.path("code").asText(existing.getCode()),
                after.path("name").asText(existing.getName()),
                after.path("dataType").asText(existing.getDataType()).toLowerCase(java.util.Locale.ROOT),
                after.path("required").asBoolean(existing.isRequired()),
                after.path("ruleJson").asText(existing.getRuleJson()),
                after.path("sourceRef").asText(existing.getSourceRef()),
                after.path("sortOrder").asInt(existing.getSortOrder()),
                existing.getCreatedAt(),
                LocalDateTime.now()
        ));
    }

    private void createLink(UUID projectId, JsonNode after) {
        LocalDateTime now = LocalDateTime.now();
        ontologyMapper.insertLinkType(new OntologyLinkType(
                uuid(after.path("id").asText()),
                projectId,
                text(after, "code"),
                text(after, "name"),
                nullableText(after, "description"),
                uuid(after.path("sourceObjectTypeId").asText()),
                uuid(after.path("targetObjectTypeId").asText()),
                after.path("cardinality").asText("MANY_TO_MANY"),
                after.path("ruleJson").asText("{}"),
                now,
                now
        ));
    }

    private void updateLink(UUID projectId, JsonNode entityId, JsonNode after) {
        OntologyLinkType existing = ontologyMapper.findLinkType(projectId, uuid(entityId.asText()))
                .orElseThrow(() -> new AppException("ONTOLOGY_LINK_TYPE_NOT_FOUND", "Link type not found"));
        ontologyMapper.updateLinkType(new OntologyLinkType(
                existing.getId(),
                projectId,
                after.path("code").asText(existing.getCode()),
                after.path("name").asText(existing.getName()),
                after.path("description").asText(existing.getDescription()),
                uuid(after.path("sourceObjectTypeId").asText(existing.getSourceObjectTypeId().toString())),
                uuid(after.path("targetObjectTypeId").asText(existing.getTargetObjectTypeId().toString())),
                after.path("cardinality").asText(existing.getCardinality()),
                after.path("ruleJson").asText(existing.getRuleJson()),
                existing.getCreatedAt(),
                LocalDateTime.now()
        ));
    }

    private void updateLayout(UUID projectId, String layoutJson) {
        LocalDateTime now = LocalDateTime.now();
        CanvasLayout layout = ontologyMapper.findCanvasLayout(projectId)
                .map(existing -> new CanvasLayout(existing.getId(), projectId, layoutJson, existing.getCreatedAt(), now))
                .orElseGet(() -> new CanvasLayout(UUID.randomUUID(), projectId, layoutJson, now, now));
        if (layout.getCreatedAt() != null && layout.getCreatedAt().equals(now)) {
            ontologyMapper.insertCanvasLayout(layout);
        } else {
            ontologyMapper.updateCanvasLayout(layout);
        }
    }

    private void addPropertyOwner(UUID projectId, JsonNode change, Set<UUID> affectedObjectTypeIds) {
        UUID propertyId = uuid(change.path("entityId").asText());
        ontologyMapper.findProperty(projectId, propertyId)
                .ifPresent(property -> affectedObjectTypeIds.add(property.getObjectTypeId()));
    }

    private void validatePrimaryKeys(UUID projectId, Set<UUID> affectedObjectTypeIds) {
        affectedObjectTypeIds.forEach(objectTypeId -> ontologyMapper.findObjectType(projectId, objectTypeId).ifPresent(objectType -> {
            String primaryKeyProperty = objectType.getPrimaryKeyProperty();
            if (primaryKeyProperty == null) {
                return;
            }
            // 存在性:主键必须指向本对象类型的属性
            OntologyProperty property = ontologyMapper.findPropertyByCode(objectType.getId(), primaryKeyProperty)
                    .orElseThrow(() -> new AppException("ONTOLOGY_COMMIT_DIFF_INVALID",
                            "Primary key property must belong to the object type"));
            // 必填性:弱主键(可空属性)会让物化去重与映射 KEY 角色失效,发布时兜底拦截
            if (!property.isRequired()) {
                throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID",
                        "Primary key property must be required: " + primaryKeyProperty);
            }
        }));
    }

    private boolean isSupported(String type) {
        return "object.create".equals(type)
                || "object.update".equals(type)
                || "object.delete".equals(type)
                || "property.create".equals(type)
                || "property.update".equals(type)
                || "property.delete".equals(type)
                || "link.create".equals(type)
                || "link.update".equals(type)
                || "link.delete".equals(type)
                || "layout.update".equals(type);
    }

    private String text(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        if (value == null || value.isBlank()) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Missing diff field: " + field);
        }
        return value;
    }

    private String nullableText(JsonNode node, String field) {
        String value = node.path(field).asText(null);
        return value == null || value.isBlank() ? null : value;
    }

    private String nullableUpdateText(JsonNode after, String field, String existing) {
        if (!after.has(field)) {
            return existing;
        }
        JsonNode value = after.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private UUID uuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Diff id must be a UUID");
        }
    }
}
