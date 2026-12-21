package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.mapper.OntologyReferenceMapper;
import com.mgdaas.whartonto.ontology.model.OntologyCommit;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Component
public class OntologyDeleteGuard {
    private final OntologyMapper ontologyMapper;
    private final OntologyReferenceMapper referenceMapper;
    private final ObjectMapper objectMapper;

    public OntologyDeleteGuard(
            OntologyMapper ontologyMapper,
            OntologyReferenceMapper referenceMapper,
            ObjectMapper objectMapper
    ) {
        this.ontologyMapper = ontologyMapper;
        this.referenceMapper = referenceMapper;
        this.objectMapper = objectMapper;
    }

    public Set<UUID> collectDeletedLinkTypeIds(List<OntologyCommit> commits) {
        List<JsonNode> allChanges = new ArrayList<>();
        for (OntologyCommit commit : commits) {
            try {
                JsonNode root = readDiffTree(commit.getDiffJson());
                JsonNode changes = root.path("changes");
                if (changes.isArray()) {
                    changes.forEach(allChanges::add);
                }
            } catch (Exception ignored) {
                // ignore malformed historical commits when scanning prior deletes
            }
        }
        Set<UUID> deletedLinkTypeIds = new LinkedHashSet<>();
        for (JsonNode change : OntologyDiffApplier.dedupeById(objectMapper.valueToTree(allChanges))) {
            if ("link.delete".equals(change.path("type").asText(null))) {
                parseUuid(change.path("entityId").asText(null)).ifPresent(deletedLinkTypeIds::add);
            }
        }
        return deletedLinkTypeIds;
    }

    public void validateDiffDeletes(UUID projectId, String diffJson, Set<UUID> alreadyDeletedLinkTypeIds) {
        JsonNode root;
        try {
            root = readDiffTree(diffJson);
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Commit diff JSON is invalid");
        }
        JsonNode rawChanges = root.path("changes");
        if (!rawChanges.isArray()) {
            return;
        }
        validateChangesDeletes(projectId, OntologyDiffApplier.dedupeById(rawChanges), alreadyDeletedLinkTypeIds);
    }

    public void validateChangesDeletes(UUID projectId, List<JsonNode> changes, Set<UUID> alreadyDeletedLinkTypeIds) {
        Set<UUID> allDeletedLinkTypeIds = new LinkedHashSet<>(alreadyDeletedLinkTypeIds);
        for (JsonNode change : changes) {
            if ("link.delete".equals(change.path("type").asText(null))) {
                allDeletedLinkTypeIds.add(requireUuid(change.path("entityId").asText(null)));
            }
        }

        List<DeleteBlocker> blockers = new ArrayList<>();
        for (JsonNode change : changes) {
            String type = change.path("type").asText(null);
            if ("link.delete".equals(type)) {
                UUID linkTypeId = requireUuid(change.path("entityId").asText(null));
                findLinkTypeBlocker(projectId, linkTypeId, change.path("entityName").asText(null))
                        .ifPresent(blockers::add);
            } else if ("property.delete".equals(type)) {
                UUID propertyId = requireUuid(change.path("entityId").asText(null));
                findPropertyBlocker(projectId, propertyId, change.path("entityName").asText(null))
                        .ifPresent(blockers::add);
            } else if ("object.delete".equals(type)) {
                UUID objectTypeId = requireUuid(change.path("entityId").asText(null));
                findObjectTypeBlocker(projectId, objectTypeId, allDeletedLinkTypeIds, change.path("entityName").asText(null))
                        .ifPresent(blockers::add);
            }
        }

        if (!blockers.isEmpty()) {
            DeleteBlocker first = blockers.get(0);
            String message = first.message();
            if (blockers.size() > 1) {
                message = message + "（另有 " + (blockers.size() - 1) + " 项删除变更也存在下游引用）";
            }
            throw new AppException(first.errorCode(), message);
        }
    }

    public void validateLinkTypeDelete(UUID projectId, UUID linkTypeId, String fallbackName) {
        findLinkTypeBlocker(projectId, linkTypeId, fallbackName).ifPresent(blocker -> {
            throw new AppException(blocker.errorCode(), blocker.message());
        });
    }

    public void validatePropertyDelete(UUID projectId, UUID propertyId, String fallbackName) {
        findPropertyBlocker(projectId, propertyId, fallbackName).ifPresent(blocker -> {
            throw new AppException(blocker.errorCode(), blocker.message());
        });
    }

    public void validateObjectTypeDelete(
            UUID projectId,
            UUID objectTypeId,
            Set<UUID> deletedLinkTypeIds,
            String fallbackName
    ) {
        findObjectTypeBlocker(projectId, objectTypeId, deletedLinkTypeIds, fallbackName).ifPresent(blocker -> {
            throw new AppException(blocker.errorCode(), blocker.message());
        });
    }

    private Optional<DeleteBlocker> findLinkTypeBlocker(UUID projectId, UUID linkTypeId, String fallbackName) {
        Map<String, Integer> usages = new LinkedHashMap<>();
        addUsage(usages, "链接映射", referenceMapper.countLinkMappingsByLinkType(linkTypeId));
        addUsage(usages, "映射草稿链接", referenceMapper.countMappingDraftLinksByLinkType(linkTypeId));
        addUsage(usages, "运行态对象关联", referenceMapper.countObjectLinksByLinkType(linkTypeId));
        addUsage(usages, "未解析对象关联", referenceMapper.countUnresolvedObjectLinksByLinkType(linkTypeId));
        addUsage(usages, "对象关联变更记录", referenceMapper.countObjectLinkChangeLogsByLinkType(linkTypeId));
        if (usages.isEmpty()) {
            return Optional.empty();
        }
        String label = ontologyMapper.findLinkType(projectId, linkTypeId)
                .map(link -> formatLabel(link.getName(), link.getCode()))
                .orElseGet(() -> fallbackLabel(fallbackName, linkTypeId));
        return Optional.of(new DeleteBlocker(
                "ONTOLOGY_LINK_TYPE_IN_USE",
                formatMessage("链接类型", label, usages)
        ));
    }

    private Optional<DeleteBlocker> findPropertyBlocker(UUID projectId, UUID propertyId, String fallbackName) {
        Map<String, Integer> usages = new LinkedHashMap<>();
        addUsage(usages, "链接映射", referenceMapper.countLinkMappingsByIdentityProperty(propertyId));
        addUsage(usages, "映射草稿字段", referenceMapper.countMappingDraftFieldsByProperty(propertyId));
        addUsage(usages, "映射草稿链接", referenceMapper.countMappingDraftLinksByIdentityProperty(propertyId));
        addUsage(usages, "属性编辑记录", referenceMapper.countObjectPropertyEditsByProperty(propertyId));
        if (usages.isEmpty()) {
            return Optional.empty();
        }
        String label = ontologyMapper.findProperty(projectId, propertyId)
                .map(property -> formatLabel(property.getName(), property.getCode()))
                .orElseGet(() -> fallbackLabel(fallbackName, propertyId));
        return Optional.of(new DeleteBlocker(
                "ONTOLOGY_PROPERTY_IN_USE",
                formatMessage("属性", label, usages)
        ));
    }

    private Optional<DeleteBlocker> findObjectTypeBlocker(
            UUID projectId,
            UUID objectTypeId,
            Set<UUID> deletedLinkTypeIds,
            String fallbackName
    ) {
        Map<String, Integer> usages = new LinkedHashMap<>();
        addUsage(usages, "链接类型", referenceMapper.countRemainingLinkTypesByObjectType(objectTypeId, deletedLinkTypeIds));
        addUsage(usages, "链接映射", referenceMapper.countLinkMappingsByObjectType(objectTypeId));
        addUsage(usages, "映射草稿链接", referenceMapper.countMappingDraftLinksByObjectType(objectTypeId));
        addUsage(usages, "映射草稿字段", referenceMapper.countMappingDraftFieldsByObjectType(objectTypeId));
        addUsage(usages, "物化任务", referenceMapper.countFunnelRunsByObjectType(objectTypeId));
        addUsage(usages, "物化关联候选", referenceMapper.countFunnelRunLinkCandidatesByObjectType(objectTypeId));
        addUsage(usages, "运行态对象数据", referenceMapper.countObjectRecordsByObjectType(objectTypeId));
        addUsage(usages, "对象来源状态", referenceMapper.countObjectSourceStatesByObjectType(objectTypeId));
        addUsage(usages, "对象属性来源记录", referenceMapper.countObjectPropertyContributionsByObjectType(objectTypeId));
        addUsage(usages, "运行态对象关联", referenceMapper.countObjectLinksByObjectTypeMapping(objectTypeId));
        addUsage(usages, "对象关联来源状态", referenceMapper.countObjectLinkSourceStatesByObjectType(objectTypeId));
        addUsage(usages, "未解析对象关联", referenceMapper.countUnresolvedObjectLinksByObjectType(objectTypeId));
        addUsage(usages, "属性编辑记录", referenceMapper.countObjectPropertyEditsByObjectType(objectTypeId));
        addUsage(usages, "对象集合", referenceMapper.countObjectSetsByObjectType(objectTypeId));
        addUsage(usages, "动作定义", referenceMapper.countActionTypesByObjectType(objectTypeId));
        addUsage(usages, "分析上下文", referenceMapper.countAnalysisContextsByObjectType(objectTypeId));
        addUsage(usages, "看板", referenceMapper.countQuiverDashboardsByObjectType(objectTypeId));
        if (usages.isEmpty()) {
            return Optional.empty();
        }
        String label = ontologyMapper.findObjectType(projectId, objectTypeId)
                .map(objectType -> formatLabel(objectType.getName(), objectType.getCode()))
                .orElseGet(() -> fallbackLabel(fallbackName, objectTypeId));
        return Optional.of(new DeleteBlocker(
                "ONTOLOGY_OBJECT_TYPE_IN_USE",
                formatMessage("对象类型", label, usages)
        ));
    }

    private void addUsage(Map<String, Integer> usages, String label, int count) {
        if (count > 0) {
            usages.merge(label, count, Integer::sum);
        }
    }

    private String formatLabel(String name, String code) {
        if (name != null && !name.isBlank() && code != null && !code.isBlank()) {
            return "「" + name + "」(" + code + ")";
        }
        if (name != null && !name.isBlank()) {
            return "「" + name + "」";
        }
        return code == null ? "" : code;
    }

    private String fallbackLabel(String fallbackName, UUID id) {
        if (fallbackName != null && !fallbackName.isBlank()) {
            return "「" + fallbackName + "」";
        }
        return id.toString();
    }

    private String formatMessage(String kind, String label, Map<String, Integer> usages) {
        String details = usages.entrySet().stream()
                .map(entry -> entry.getKey() + "(" + entry.getValue() + ")")
                .collect(Collectors.joining("、"));
        return "无法删除" + kind + label + "：仍被 " + details + " 引用，请先清理下游引用后再提交";
    }

    private JsonNode readDiffTree(String diffJson) throws Exception {
        JsonNode root = objectMapper.readTree(diffJson);
        return root.isTextual() ? objectMapper.readTree(root.asText()) : root;
    }

    private UUID requireUuid(String value) {
        return parseUuid(value)
                .orElseThrow(() -> new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Diff id must be a UUID"));
    }

    private Optional<UUID> parseUuid(String value) {
        if (value == null || value.isBlank()) {
            return Optional.empty();
        }
        try {
            return Optional.of(UUID.fromString(value));
        } catch (IllegalArgumentException exception) {
            return Optional.empty();
        }
    }

    private record DeleteBlocker(String errorCode, String message) {
    }
}
