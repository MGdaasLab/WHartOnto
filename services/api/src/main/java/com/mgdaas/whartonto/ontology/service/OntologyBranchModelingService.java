package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.api.CreateCommitRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeUpdateRequest;
import com.mgdaas.whartonto.ontology.api.ObjectTypeRequest;
import com.mgdaas.whartonto.ontology.api.PropertyRequest;
import com.mgdaas.whartonto.ontology.api.PropertyUpdateRequest;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyCommit;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * WHONTO-101:MCP 建模写操作的分支化入口。
 *
 * 平台的版本管控是 git 风格工作流:分支 → commit → merge proposal → 审核发布,
 * 发布时才由 {@link OntologyDiffApplier} 把 diff 应用到 main 工作模型表。
 * 控制台与 AI vibe 建模都只产出结构化 diff;本服务让 MCP 建模工具对齐同一约束:
 * 每次建模写操作只在该分支上生成一个结构化 diff commit,不直接写 main 工作模型。
 *
 * diff 结构与 OntologyDiffApplier / 控制台 ontologyWorkflow / AI ModelingChanges 对齐
 * (id/type/entityId/entityName/before/after/summary)。
 *
 * 校验基于"分支可见状态"(main 工作模型 ∪ 分支已有 commits):同一分支内先建对象再引用
 * (属性/链接端点、修改)是合法建模序列,发布时 DiffApplier 的应用顺序保证语义一致。
 */
@Service
public class OntologyBranchModelingService {
    private static final Set<String> DATA_TYPES = Set.of(
            "string", "number", "boolean", "date", "datetime", "enum", "reference", "json");
    private static final Set<String> CARDINALITIES = Set.of(
            "ONE_TO_ONE", "ONE_TO_MANY", "MANY_TO_ONE", "MANY_TO_MANY");

    private final OntologyMapper ontologyMapper;
    private final OntologyWorkflowService workflowService;
    private final ProjectService projectService;
    private final AuditEventService auditEventService;
    private final ObjectMapper jsonMapper;

    public OntologyBranchModelingService(
            OntologyMapper ontologyMapper,
            OntologyWorkflowService workflowService,
            ProjectService projectService,
            AuditEventService auditEventService,
            ObjectMapper jsonMapper
    ) {
        this.ontologyMapper = ontologyMapper;
        this.workflowService = workflowService;
        this.projectService = projectService;
        this.auditEventService = auditEventService;
        this.jsonMapper = jsonMapper;
    }

    /** 分支建模结果:变更实体 id(发布时即工作模型主键)+ 承载变更的 commit + 内联属性实体 id。 */
    public record BranchModelingResult(UUID entityId, OntologyCommit commit, List<UUID> propertyIds) {
        public BranchModelingResult(UUID entityId, OntologyCommit commit) {
            this(entityId, commit, List.of());
        }
    }

    @Transactional
    public BranchModelingResult createObjectType(UUID projectId, UUID branchId, ObjectTypeRequest request) {
        return createObjectType(projectId, branchId, request, List.of());
    }

    @Transactional
    public BranchModelingResult createObjectType(
            UUID projectId, UUID branchId, ObjectTypeRequest request, List<PropertyRequest> properties) {
        properties = properties == null ? List.of() : properties;
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        ensureObjectCodeAvailable(state, null, request.code());

        // 先全量校验再组 diff:任何失败都不留 commit
        Set<String> inlineCodes = new LinkedHashSet<>();
        for (PropertyRequest property : properties) {
            validateDataType(property.dataType());
            if (!inlineCodes.add(property.code())) {
                throw new AppException("ONTOLOGY_PROPERTY_CODE_EXISTS",
                        "Duplicate inline property code: " + property.code());
            }
        }
        boolean hasInlineProperties = !inlineCodes.isEmpty();
        if (hasInlineProperties && request.primaryKeyProperty() != null
                && !inlineCodes.contains(request.primaryKeyProperty())) {
            throw new AppException("ONTOLOGY_PRIMARY_KEY_INVALID",
                    "primaryKeyProperty must match one inline property code: " + request.primaryKeyProperty());
        }
        // 内联属性校验完成后再做主键守卫:主键属性必须 required=true
        if (hasInlineProperties && request.primaryKeyProperty() != null) {
            properties.stream()
                    .filter(property -> request.primaryKeyProperty().equals(property.code()))
                    .findFirst()
                    .ifPresent(pkProperty -> {
                        if (!pkProperty.required()) {
                            throw new AppException("ONTOLOGY_PRIMARY_KEY_INVALID",
                                    "Primary key property must be required: " + request.primaryKeyProperty());
                        }
                    });
        }

        UUID entityId = UUID.randomUUID();
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", entityId);
        after.put("code", request.code());
        after.put("name", request.name());
        putIfPresent(after, "description", request.description());
        putIfPresent(after, "primaryKeyProperty", request.primaryKeyProperty());
        after.put("status", "DRAFT");

        List<Map<String, Object>> changes = new ArrayList<>();
        changes.add(change("object.create", entityId, request.name(), null, after,
                "新增对象：" + request.name()));

        List<UUID> propertyIds = new ArrayList<>();
        int index = 0;
        for (PropertyRequest property : properties) {
            UUID propertyId = UUID.randomUUID();
            Map<String, Object> propertyAfter = new LinkedHashMap<>();
            propertyAfter.put("id", propertyId);
            propertyAfter.put("objectTypeId", entityId);
            propertyAfter.put("code", property.code());
            propertyAfter.put("name", property.name());
            propertyAfter.put("dataType", property.dataType().toLowerCase(Locale.ROOT));
            propertyAfter.put("required", property.required());
            propertyAfter.put("ruleJson", normalizePropertyRuleJson(property.dataType(), property.ruleJson()));
            if (property.sourceRef() != null && !property.sourceRef().isBlank()) {
                propertyAfter.put("sourceRef", property.sourceRef());
            }
            propertyAfter.put("sortOrder",
                    property.sortOrder() != null ? property.sortOrder() : (index + 1) * 10);
            changes.add(change("property.create", propertyId, property.name(), null, propertyAfter,
                    "新增属性：" + property.name()));
            propertyIds.add(propertyId);
            index++;
        }

        String summary = hasInlineProperties
                ? "新增对象：" + request.name() + "（含 " + propertyIds.size() + " 属性）"
                : "新增对象：" + request.name();
        OntologyCommit commit = commitChanges(projectId, actorId, branchId, changes, summary,
                "MCP 建模：新增对象 " + request.code()
                        + (hasInlineProperties ? "（含 " + propertyIds.size() + " 属性）" : ""));
        return new BranchModelingResult(entityId, commit, propertyIds);
    }

    @Transactional
    public BranchModelingResult updateObjectType(
            UUID projectId, UUID branchId, UUID objectTypeId, ObjectTypeRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        Map<String, Object> existing = state.requireObject(objectTypeId);
        ensureObjectCodeAvailable(state, objectTypeId, request.code());
        ensurePrimaryKeyValid(state, objectTypeId, request.primaryKeyProperty());

        // before 为分支可见快照;after 只带变更值,发布时 DiffApplier 对缺省字段保留原值
        Map<String, Object> before = new LinkedHashMap<>(existing);
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("code", request.code());
        after.put("name", request.name());
        if (request.description() != null) {
            after.put("description", request.description());
        }
        after.put("primaryKeyProperty", request.primaryKeyProperty());

        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("object.update", objectTypeId, request.name(), before, after,
                        "修改对象：" + request.name())),
                "修改对象：" + request.name(), "MCP 建模：修改对象 " + request.code());
        return new BranchModelingResult(objectTypeId, commit);
    }

    @Transactional
    public BranchModelingResult createProperty(
            UUID projectId, UUID branchId, UUID objectTypeId, PropertyRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        state.requireObject(objectTypeId);
        validateDataType(request.dataType());
        ensurePropertyCodeAvailable(state, objectTypeId, null, request.code());

        UUID entityId = UUID.randomUUID();
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", entityId);
        after.put("objectTypeId", objectTypeId);
        after.put("code", request.code());
        after.put("name", request.name());
        after.put("dataType", request.dataType().toLowerCase(Locale.ROOT));
        after.put("required", request.required());
        after.put("ruleJson", normalizePropertyRuleJson(request.dataType(), request.ruleJson()));
        if (request.sourceRef() != null && !request.sourceRef().isBlank()) {
            after.put("sourceRef", request.sourceRef());
        }
        int sortOrder = request.sortOrder() != null ? request.sortOrder()
                : (state.propertyCount(objectTypeId) + 1) * 10;
        after.put("sortOrder", sortOrder);

        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("property.create", entityId, request.name(), null, after,
                        "新增属性：" + request.name())),
                "新增属性：" + request.name(), "MCP 建模：对象 " + objectTypeId + " 新增属性 " + request.code());
        return new BranchModelingResult(entityId, commit);
    }

    @Transactional
    public BranchModelingResult createLinkType(UUID projectId, UUID branchId, LinkTypeRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        String cardinality = request.cardinality().toUpperCase(Locale.ROOT);
        if (!CARDINALITIES.contains(cardinality)) {
            throw new AppException("ONTOLOGY_INVALID_CARDINALITY", "Unsupported link cardinality");
        }
        state.requireObject(request.sourceObjectTypeId());
        state.requireObject(request.targetObjectTypeId());
        ensureLinkCodeAvailable(state, null, request.code());

        UUID entityId = UUID.randomUUID();
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", entityId);
        after.put("code", request.code());
        after.put("name", request.name());
        putIfPresent(after, "description", request.description());
        after.put("sourceObjectTypeId", request.sourceObjectTypeId());
        after.put("targetObjectTypeId", request.targetObjectTypeId());
        after.put("cardinality", cardinality);
        after.put("ruleJson", normalizeJson(request.ruleJson()));

        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("link.create", entityId, request.name(), null, after,
                        "新增链接：" + request.name())),
                "新增链接：" + request.name(), "MCP 建模：新增链接 " + request.code());
        return new BranchModelingResult(entityId, commit);
    }

    @Transactional
    public BranchModelingResult updateProperty(
            UUID projectId, UUID branchId, UUID propertyId, PropertyUpdateRequest patch) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        if (patch.isEmpty()) {
            throw new AppException("MCP_ARGUMENT_REQUIRED", "At least one property field to update is required");
        }
        Map<String, Object> before = state.requireProperty(propertyId);
        if (patch.dataType() != null) {
            validateDataType(patch.dataType());
        }
        UUID objectTypeId = UUID.fromString(String.valueOf(before.get("objectTypeId")));
        if (patch.code() != null && !patch.code().equals(before.get("code"))) {
            ensurePrimaryKeyNotOrphaned(projectId, state, objectTypeId, before.get("code"));
            ensurePropertyCodeAvailable(state, objectTypeId, propertyId, patch.code());
        }
        // after 为全量合并(before 基线 + 补丁覆盖):changeId 按实体+操作稳定,
        // aggregateDiff 去重只保留最后一次出现,全量 after 保证 last-wins 结果是前序变更的超集
        Map<String, Object> after = new LinkedHashMap<>(before);
        putIfNotNull(after, "code", patch.code());
        putIfNotNull(after, "name", patch.name());
        putIfNotNull(after, "dataType", patch.dataType() == null ? null : patch.dataType().toLowerCase(Locale.ROOT));
        putIfNotNull(after, "required", patch.required());
        putIfNotNull(after, "ruleJson", patch.ruleJson() == null ? null
                : normalizePropertyRuleJson(patch.dataType() != null ? patch.dataType() : String.valueOf(before.get("dataType")), patch.ruleJson()));
        putIfNotNull(after, "sourceRef", patch.sourceRef());
        putIfNotNull(after, "sortOrder", patch.sortOrder());

        String name = patch.name() != null ? patch.name() : String.valueOf(before.get("name"));
        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("property.update", propertyId, name, before, after, "修改属性：" + name)),
                "修改属性：" + name, "MCP 建模：修改属性 " + propertyId);
        return new BranchModelingResult(propertyId, commit);
    }

    @Transactional
    public BranchModelingResult deleteProperty(UUID projectId, UUID branchId, UUID propertyId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        Map<String, Object> before = state.requireProperty(propertyId);
        // 主键属性删除后 primaryKeyProperty 会悬空,发布前必须先经 update_object_type 清掉主键
        UUID objectTypeId = UUID.fromString(String.valueOf(before.get("objectTypeId")));
        ensurePrimaryKeyNotOrphaned(projectId, state, objectTypeId, before.get("code"));
        String name = String.valueOf(before.get("name"));
        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("property.delete", propertyId, name, before, null, "删除属性：" + name)),
                "删除属性：" + name, "MCP 建模：删除属性 " + before.get("code"));
        return new BranchModelingResult(propertyId, commit);
    }

    @Transactional
    public BranchModelingResult updateLinkType(
            UUID projectId, UUID branchId, UUID linkTypeId, LinkTypeUpdateRequest patch) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        if (patch.isEmpty()) {
            throw new AppException("MCP_ARGUMENT_REQUIRED", "At least one link type field to update is required");
        }
        Map<String, Object> before = state.requireLink(linkTypeId);
        if (patch.cardinality() != null && !CARDINALITIES.contains(patch.cardinality().toUpperCase(Locale.ROOT))) {
            throw new AppException("ONTOLOGY_INVALID_CARDINALITY", "Unsupported link cardinality");
        }
        if (patch.sourceObjectTypeId() != null) {
            state.requireObject(patch.sourceObjectTypeId());
        }
        if (patch.targetObjectTypeId() != null) {
            state.requireObject(patch.targetObjectTypeId());
        }
        if (patch.code() != null && !patch.code().equals(before.get("code"))) {
            ensureLinkCodeAvailable(state, linkTypeId, patch.code());
        }
        // after 为全量合并(before 基线 + 补丁覆盖):与 updateProperty 同理,聚合去重 last-wins 才正确
        Map<String, Object> after = new LinkedHashMap<>(before);
        putIfNotNull(after, "code", patch.code());
        putIfNotNull(after, "name", patch.name());
        putIfNotNull(after, "description", patch.description());
        putIfNotNull(after, "sourceObjectTypeId",
                patch.sourceObjectTypeId() == null ? null : patch.sourceObjectTypeId().toString());
        putIfNotNull(after, "targetObjectTypeId",
                patch.targetObjectTypeId() == null ? null : patch.targetObjectTypeId().toString());
        putIfNotNull(after, "cardinality",
                patch.cardinality() == null ? null : patch.cardinality().toUpperCase(Locale.ROOT));
        putIfNotNull(after, "ruleJson", patch.ruleJson() == null ? null : normalizeJson(patch.ruleJson()));

        String name = patch.name() != null ? patch.name() : String.valueOf(before.get("name"));
        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("link.update", linkTypeId, name, before, after, "修改链接：" + name)),
                "修改链接：" + name, "MCP 建模：修改链接 " + linkTypeId);
        return new BranchModelingResult(linkTypeId, commit);
    }

    @Transactional
    public BranchModelingResult deleteLinkType(UUID projectId, UUID branchId, UUID linkTypeId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        Map<String, Object> before = state.requireLink(linkTypeId);
        String name = String.valueOf(before.get("name"));
        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("link.delete", linkTypeId, name, before, null, "删除链接：" + name)),
                "删除链接：" + name, "MCP 建模：删除链接 " + before.get("code"));
        return new BranchModelingResult(linkTypeId, commit);
    }

    @Transactional
    public BranchModelingResult deleteObjectType(UUID projectId, UUID branchId, UUID objectTypeId) {
        UUID actorId = CurrentUserContext.requireUserId();
        projectService.requirePermission(projectId, ProjectPermission.ONTOLOGY_BRANCH_WRITE);
        BranchVisibleState state = requireOpenBranch(projectId, branchId);
        Map<String, Object> target = state.requireObject(objectTypeId);
        if (state.hasProperties(objectTypeId) || state.hasLinksTouching(objectTypeId)) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_IN_USE",
                    "Object type still has properties or link types in the branch-visible state");
        }
        // before 优先取 main 全量行(含 description/status),main 不存在则用分支可见实体
        Map<String, Object> before = ontologyMapper.findObjectType(projectId, objectTypeId)
                .map(type -> {
                    Map<String, Object> full = new LinkedHashMap<>();
                    full.put("id", type.getId().toString());
                    full.put("code", type.getCode());
                    full.put("name", type.getName());
                    if (type.getDescription() != null) {
                        full.put("description", type.getDescription());
                    }
                    if (type.getPrimaryKeyProperty() != null) {
                        full.put("primaryKeyProperty", type.getPrimaryKeyProperty());
                    }
                    full.put("status", type.getStatus());
                    return full;
                })
                .orElse(target);
        String name = String.valueOf(before.get("name"));
        OntologyCommit commit = commitChanges(projectId, actorId, branchId,
                List.of(change("object.delete", objectTypeId, name, before, null, "删除对象：" + name)),
                "删除对象：" + name, "MCP 建模：删除对象 " + before.get("code"));
        return new BranchModelingResult(objectTypeId, commit);
    }

    private void putIfNotNull(Map<String, Object> target, String key, Object value) {
        if (value != null) {
            target.put(key, value);
        }
    }

    private Map<String, Object> change(
            String type, UUID entityId, String entityName,
            Map<String, Object> before, Map<String, Object> after, String summary) {
        Map<String, Object> change = new LinkedHashMap<>();
        change.put("id", changeId(type, entityId));
        change.put("type", type);
        change.put("entityId", entityId.toString());
        change.put("entityName", entityName);
        change.put("before", before);
        change.put("after", after);
        change.put("summary", summary);
        return change;
    }

    private OntologyCommit commitChanges(
            UUID projectId, UUID actorId, UUID branchId,
            List<Map<String, Object>> changes, String summary, String description) {
        Map<String, Object> diff = new LinkedHashMap<>();
        diff.put("changes", changes);
        OntologyCommit commit = workflowService.createCommit(projectId, branchId, new CreateCommitRequest(
                summary, description, writeJson(diff)));
        auditEventService.record(projectId, actorId, "ONTOLOGY_BRANCH_MODELING_COMMITTED",
                "ontology_commit", commit.getId().toString(),
                "{\"branchId\":\"" + branchId + "\",\"type\":\"" + changes.getFirst().get("type") + "\"}");
        return commit;
    }

    /** 校验分支 OPEN 并返回分支可见状态(main 工作模型 ∪ 分支已有 commits)。 */
    private BranchVisibleState requireOpenBranch(UUID projectId, UUID branchId) {
        var branch = workflowService.getBranch(projectId, branchId);
        if (!"OPEN".equals(branch.getStatus())) {
            throw new AppException("ONTOLOGY_BRANCH_NOT_OPEN",
                    "Branch must be OPEN to receive modeling changes; create a branch via ontology.create_branch first");
        }
        return visibleState(projectId, branchId);
    }

    /**
     * 分支可见状态 = main 工作模型 ∪ 分支已有 commits 的 diff。
     * 同一分支内先 object.create 再引用该实体(property/link 端点、update)是合法建模序列;
     * 发布时 DiffApplier 按 object.create 先于 property/link 的顺序应用,语义一致。
     */
    private BranchVisibleState visibleState(UUID projectId, UUID branchId) {
        BranchVisibleState state = new BranchVisibleState();
        ontologyMapper.findObjectTypes(projectId)
                .forEach(type -> state.putExistingObject(type.getId().toString(), type.getCode()));
        for (OntologyLinkType link : ontologyMapper.findLinkTypes(projectId)) {
            state.putExistingLink(link);
        }
        for (OntologyProperty property : ontologyMapper.findPropertiesByProject(projectId)) {
            state.putExistingProperty(property);
        }
        for (OntologyCommit commit : workflowService.listCommits(projectId, branchId)) {
            JsonNode changes = readTree(commit.getDiffJson()).path("changes");
            for (JsonNode change : changes) {
                applyChangeToState(state, change);
            }
        }
        return state;
    }

    private void applyChangeToState(BranchVisibleState state, JsonNode change) {
        String type = change.path("type").asText("");
        switch (type) {
            case "object.create" -> state.putObject(change.path("after"));
            case "object.update" -> state.updateObject(change.path("entityId"), change.path("after"));
            case "object.delete" -> state.objectTypes.remove(uuid(change.path("entityId").asText()));
            case "link.create" -> state.putLink(change.path("after"));
            case "link.update" -> state.updateLink(change.path("entityId"), change.path("after"));
            case "link.delete" -> state.linkTypes.remove(uuid(change.path("entityId").asText()));
            case "property.create" -> state.putProperty(BranchVisibleState.mutable(change.path("after")));
            case "property.update" -> state.updateProperty(uuid(change.path("entityId").asText()), BranchVisibleState.mutable(change.path("after")));
            case "property.delete" -> state.removeProperty(uuid(change.path("entityId").asText()));
            default -> {
            }
        }
    }

    /** 分支可见的对象/链接/属性实体(main 工作模型 ∪ 分支已有 commits 的 diff 投影)。 */
    private static final class BranchVisibleState {
        private final Map<UUID, Map<String, Object>> objectTypes = new LinkedHashMap<>();
        private final Map<UUID, Map<String, Object>> linkTypes = new LinkedHashMap<>();
        private final Map<UUID, Map<String, Object>> properties = new LinkedHashMap<>();

        private void putExistingObject(String id, String code) {
            Map<String, Object> entity = new LinkedHashMap<>();
            entity.put("id", id);
            entity.put("code", code);
            objectTypes.put(UUID.fromString(id), entity);
        }

        private void putExistingLink(OntologyLinkType link) {
            Map<String, Object> entity = new LinkedHashMap<>();
            entity.put("id", link.getId().toString());
            entity.put("code", link.getCode());
            entity.put("name", link.getName());
            entity.put("description", link.getDescription());
            entity.put("sourceObjectTypeId", link.getSourceObjectTypeId().toString());
            entity.put("targetObjectTypeId", link.getTargetObjectTypeId().toString());
            entity.put("cardinality", link.getCardinality());
            entity.put("ruleJson", link.getRuleJson() == null || link.getRuleJson().isBlank() ? "{}" : link.getRuleJson());
            linkTypes.put(link.getId(), entity);
        }

        private void putExistingProperty(OntologyProperty property) {
            Map<String, Object> entity = new LinkedHashMap<>();
            entity.put("id", property.getId().toString());
            entity.put("objectTypeId", property.getObjectTypeId().toString());
            entity.put("code", property.getCode());
            entity.put("name", property.getName());
            entity.put("dataType", property.getDataType());
            entity.put("required", property.isRequired());
            entity.put("ruleJson", property.getRuleJson() == null || property.getRuleJson().isBlank() ? "{}" : property.getRuleJson());
            if (property.getSourceRef() != null) {
                entity.put("sourceRef", property.getSourceRef());
            }
            entity.put("sortOrder", property.getSortOrder());
            properties.put(property.getId(), entity);
        }

        private void putObject(JsonNode after) {
            objectTypes.put(uuid(after.path("id").asText()), mutable(after));
        }

        private void updateObject(JsonNode entityId, JsonNode after) {
            Map<String, Object> existing = objectTypes.get(uuid(entityId.asText()));
            if (existing != null) {
                existing.putAll(mutable(after));
            }
        }

        private void putLink(JsonNode after) {
            linkTypes.put(uuid(after.path("id").asText()), mutable(after));
        }

        private void updateLink(JsonNode entityId, JsonNode after) {
            Map<String, Object> existing = linkTypes.get(uuid(entityId.asText()));
            if (existing != null) {
                existing.putAll(mutable(after));
            }
        }

        private void putProperty(Map<String, Object> after) {
            properties.put(UUID.fromString(String.valueOf(after.get("id"))), after);
        }

        private void updateProperty(UUID entityId, Map<String, Object> after) {
            Map<String, Object> existing = properties.get(entityId);
            if (existing != null) {
                existing.putAll(after);
            }
        }

        private void removeProperty(UUID entityId) {
            properties.remove(entityId);
        }

        Optional<Map<String, Object>> objectByCode(String code) {
            return objectTypes.values().stream()
                    .filter(type -> code.equals(type.get("code")))
                    .findFirst();
        }

        Optional<Map<String, Object>> linkByCode(String code) {
            return linkTypes.values().stream()
                    .filter(link -> code.equals(link.get("code")))
                    .findFirst();
        }

        boolean hasPropertyCode(UUID objectTypeId, String code, UUID excludingPropertyId) {
            return properties.values().stream().anyMatch(property ->
                    objectTypeId.toString().equals(String.valueOf(property.get("objectTypeId")))
                            && code.equals(property.get("code"))
                            && (excludingPropertyId == null || !excludingPropertyId.toString().equals(String.valueOf(property.get("id")))));
        }

        boolean hasProperties(UUID objectTypeId) {
            return properties.values().stream()
                    .anyMatch(property -> objectTypeId.toString().equals(String.valueOf(property.get("objectTypeId"))));
        }

        boolean hasLinksTouching(UUID objectTypeId) {
            String id = objectTypeId.toString();
            return linkTypes.values().stream().anyMatch(link ->
                    id.equals(String.valueOf(link.get("sourceObjectTypeId")))
                            || id.equals(String.valueOf(link.get("targetObjectTypeId"))));
        }

        int propertyCount(UUID objectTypeId) {
            return (int) properties.values().stream()
                    .filter(property -> objectTypeId.toString().equals(String.valueOf(property.get("objectTypeId"))))
                    .count();
        }

        Map<String, Object> requireObject(UUID id) {
            Map<String, Object> type = objectTypes.get(id);
            if (type == null) {
                throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
            }
            return type;
        }

        Map<String, Object> requireLink(UUID id) {
            Map<String, Object> link = linkTypes.get(id);
            if (link == null) {
                throw new AppException("ONTOLOGY_LINK_TYPE_NOT_FOUND", "Link type not found");
            }
            return link;
        }

        Map<String, Object> requireProperty(UUID id) {
            Map<String, Object> property = properties.get(id);
            if (property == null) {
                throw new AppException("ONTOLOGY_PROPERTY_NOT_FOUND", "Property not found");
            }
            return property;
        }

        Optional<Map<String, Object>> propertyByCode(UUID objectTypeId, String code) {
            return properties.values().stream()
                    .filter(property -> objectTypeId.toString().equals(String.valueOf(property.get("objectTypeId")))
                            && code.equals(property.get("code")))
                    .findFirst();
        }

        private static Map<String, Object> mutable(JsonNode node) {
            try {
                return new ObjectMapper().convertValue(node, new TypeReference<Map<String, Object>>() {
                });
            } catch (Exception exception) {
                throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Failed to read branch diff");
            }
        }
    }

    private static UUID uuid(String value) {
        try {
            return UUID.fromString(value);
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Diff id must be a UUID");
        }
    }

    private JsonNode readTree(String json) {
        try {
            JsonNode root = jsonMapper.readTree(json);
            return root.isTextual() ? jsonMapper.readTree(root.asText()) : root;
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Failed to read branch commit diff");
        }
    }

    private void ensureObjectCodeAvailable(BranchVisibleState state, UUID currentId, String code) {
        state.objectByCode(code).ifPresent(existing -> {
            if (currentId == null || !existing.get("id").toString().equals(currentId.toString())) {
                throw new AppException("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS", "Object type code already exists");
            }
        });
    }

    /** 属性编码:分支可见状态(main ∪ 分支)内同对象不可重复。 */
    private void ensurePropertyCodeAvailable(BranchVisibleState state, UUID objectTypeId, UUID propertyId, String code) {
        if (state.hasPropertyCode(objectTypeId, code, propertyId)) {
            throw new AppException("ONTOLOGY_PROPERTY_CODE_EXISTS", "Property code already exists");
        }
    }

    /**
     * 主键属性守卫:主键属性必须在该对象类型的分支可见属性里,且 required=true。
     *
     * 弱主键(可空属性)会让物化去重与映射 KEY 角色失效:
     * FunnelCandidateBuilder/FunnelPreflightService 都假定主键值恒存在。
     * 两级防线:建模提交前在这里拦截(错误尽早暴露、不留 commit);
     * 发布时 OntologyDiffApplier.validatePrimaryKeys 对 main 行兜底存在性校验。
     */
    private void ensurePrimaryKeyValid(BranchVisibleState state, UUID objectTypeId, String primaryKeyProperty) {
        if (primaryKeyProperty == null || primaryKeyProperty.isBlank()) {
            return;
        }
        Map<String, Object> property = state.propertyByCode(objectTypeId, primaryKeyProperty)
                .orElseThrow(() -> new AppException("ONTOLOGY_PRIMARY_KEY_INVALID",
                        "Primary key property not found on the object type: " + primaryKeyProperty));
        if (!Boolean.TRUE.equals(property.get("required"))
                && !"true".equals(String.valueOf(property.get("required")))) {
            throw new AppException("ONTOLOGY_PRIMARY_KEY_INVALID",
                    "Primary key property must be required: " + primaryKeyProperty);
        }
    }

    /**
     * 主键悬空守卫:父对象类型(分支可见实体或 main 行)的 primaryKeyProperty
     * 等于该属性当前 code 时,删除或改名都会让主键指向不存在的属性,提交前拒绝。
     */
    private void ensurePrimaryKeyNotOrphaned(
            UUID projectId, BranchVisibleState state, UUID objectTypeId, Object propertyCode) {
        if (propertyCode == null) {
            return;
        }
        String code = String.valueOf(propertyCode);
        String visiblePk = state.requireObject(objectTypeId).get("primaryKeyProperty") == null
                ? null : String.valueOf(state.requireObject(objectTypeId).get("primaryKeyProperty"));
        String mainPk = ontologyMapper.findObjectType(projectId, objectTypeId)
                .map(OntologyObjectType::getPrimaryKeyProperty)
                .orElse(null);
        if (code.equals(visiblePk) || code.equals(mainPk)) {
            throw new AppException("ONTOLOGY_PRIMARY_KEY_INVALID",
                    "Property is the object type's primary key; clear primaryKeyProperty via "
                            + "ontology.update_object_type before deleting it");
        }
    }

    private void ensureLinkCodeAvailable(BranchVisibleState state, UUID currentId, String code) {
        state.linkByCode(code).ifPresent(existing -> {
            if (currentId == null || !existing.get("id").toString().equals(currentId.toString())) {
                throw new AppException("ONTOLOGY_LINK_TYPE_CODE_EXISTS", "Link type code already exists");
            }
        });
    }

    private void validateDataType(String dataType) {
        if (!DATA_TYPES.contains(dataType.toLowerCase(Locale.ROOT))) {
            throw new AppException("ONTOLOGY_INVALID_DATA_TYPE", "Unsupported property data type");
        }
    }

    private String changeId(String type, UUID entityId) {
        return switch (type) {
            case "object.update" -> "change-object-update-" + entityId;
            case "property.create" -> "change-property-" + entityId;
            case "object.delete" -> "change-object-delete-" + entityId;
            case "property.update" -> "change-property-update-" + entityId;
            case "property.delete" -> "change-property-delete-" + entityId;
            case "link.update" -> "change-link-update-" + entityId;
            case "link.delete" -> "change-link-delete-" + entityId;
            default -> "change-" + entityId;
        };
    }

    private void putIfPresent(Map<String, Object> target, String key, String value) {
        if (value != null && !value.isBlank()) {
            target.put(key, value);
        }
    }

    private String normalizeJson(String json) {
        return json == null || json.isBlank() ? "{}" : json;
    }

    /** enum 属性 ruleJson 键名规范化(values -> enumValues),统一两套历史键名。 */
    private String normalizePropertyRuleJson(String dataType, String ruleJson) {
        return EnumRuleJson.normalize(dataType, normalizeJson(ruleJson), jsonMapper);
    }

    private String writeJson(Map<String, Object> payload) {
        try {
            return jsonMapper.writeValueAsString(payload);
        } catch (Exception exception) {
            throw new AppException("ONTOLOGY_COMMIT_DIFF_INVALID", "Failed to serialize modeling diff");
        }
    }
}
