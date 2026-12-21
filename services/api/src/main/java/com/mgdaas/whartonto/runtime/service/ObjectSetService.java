package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.PropertyOutputSanitizer;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.model.ProjectRole;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.CreateObjectSetRequest;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.api.ObjectRecordSummary;
import com.mgdaas.whartonto.runtime.api.ObjectSetSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.ObjectSet;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.PostgresObjectQueryExecutor;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectSetService {
    private static final int MAX_STATIC_MEMBERS = 5_000;
    private final RuntimeMapper runtimeMapper;
    private final AdvancedObjectQueryService queryService;
    private final PostgresObjectQueryExecutor fallback;
    private final ProjectAuthorizationService authorization;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final PropertyOutputSanitizer propertySanitizer;
    private final AuditEventService audit;
    private final ObjectMapper objectMapper;

    public ObjectSetService(RuntimeMapper runtimeMapper, AdvancedObjectQueryService queryService,
                            PostgresObjectQueryExecutor fallback, ProjectAuthorizationService authorization,
                            DataAccessEvaluator dataAccessEvaluator, PropertyOutputSanitizer propertySanitizer,
                            AuditEventService audit, ObjectMapper objectMapper) {
        this.runtimeMapper = runtimeMapper;
        this.queryService = queryService;
        this.fallback = fallback;
        this.authorization = authorization;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.propertySanitizer = propertySanitizer;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ObjectSetSummary create(UUID projectId, CreateObjectSetRequest request) {
        UUID userId = requireAccess(projectId);
        if (request == null || request.name() == null || request.name().isBlank() || request.name().trim().length() > 255) {
            throw new AppException("OBJECT_SET_NAME_INVALID", "Object set name is required and must not exceed 255 characters");
        }
        String mode = upper(request.mode());
        String visibility = upper(request.visibility());
        if (!List.of("DYNAMIC", "STATIC").contains(mode) || !List.of("PRIVATE", "PROJECT").contains(visibility)) {
            throw new AppException("OBJECT_SET_REQUEST_INVALID", "Object set mode or visibility is invalid");
        }
        ValidatedObjectQuery validated = queryService.validate(projectId, request.query());
        ObjectQueryRequest normalized = normalized(validated, 0, 200);
        // WHONTO-38 Task 5：创建即解析当前用户画像——类型被拒 ⇒ "物理不存在"（同
        // ObjectQueryService.rowFilter 语义）；STATIC 固化也只固化创建者可见的成员。
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, userId);
        if (!profile.typeVisible(validated.objectTypeId())) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        RowVisibilityFilter.Fragment filter = RowVisibilityFilter.sqlFragment(profile).orElse(null);
        List<UUID> members = "STATIC".equals(mode) ? capture(validated, filter) : List.of();
        LocalDateTime now = LocalDateTime.now();
        ObjectSet objectSet = new ObjectSet();
        objectSet.setId(UUID.randomUUID());
        objectSet.setProjectId(projectId);
        objectSet.setObjectTypeId(validated.objectTypeId());
        objectSet.setName(request.name().trim());
        objectSet.setDescription(trim(request.description(), 1000));
        objectSet.setMode(mode);
        objectSet.setVisibility(visibility);
        objectSet.setOwnerId(userId);
        objectSet.setQueryJson(write(normalized));
        objectSet.setVersion(1);
        objectSet.setCreatedAt(now);
        objectSet.setUpdatedAt(now);
        try {
            runtimeMapper.insertObjectSet(objectSet);
            for (int i = 0; i < members.size(); i++) {
                runtimeMapper.insertObjectSetMember(objectSet.getId(), members.get(i), i, now);
            }
        } catch (DataIntegrityViolationException exception) {
            throw new AppException("OBJECT_SET_NAME_EXISTS", "An object set with this name already exists");
        }
        audit.record(projectId, userId, "OBJECT_SET_CREATED", "object_set", objectSet.getId().toString(),
                "{\"mode\":\"" + mode + "\"}");
        return summary(objectSet, members.size());
    }

    @Transactional(readOnly = true)
    public List<ObjectSetSummary> list(UUID projectId) {
        UUID userId = requireAccess(projectId);
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, userId);
        return runtimeMapper.findVisibleObjectSets(projectId, userId).stream()
                .map(set -> summary(set, memberCount(set, profile))).toList();
    }

    @Transactional(readOnly = true)
    public ObjectSetSummary get(UUID projectId, UUID id) {
        UUID userId = requireAccess(projectId);
        ObjectSet set = visible(projectId, id, userId);
        return summary(set, memberCount(set, dataAccessEvaluator.profile(projectId, userId)));
    }

    @Transactional(readOnly = true)
    public ObjectPage resolve(UUID projectId, UUID id, int page, int size) {
        UUID userId = requireAccess(projectId);
        if (page < 0 || size < 1 || size > 200 || ((long) page + 1) * size > 10_000) {
            throw new AppException("OBJECT_QUERY_PAGE_INVALID", "Page or size is invalid");
        }
        ObjectSet set = visible(projectId, id, userId);
        if ("DYNAMIC".equals(set.getMode())) {
            ObjectQueryRequest saved = readQuery(set.getQueryJson());
            // DYNAMIC 经 queryService.search，已在 AdvancedObjectQueryService 行过滤 + 出口遮蔽
            return queryService.search(projectId, new ObjectQueryRequest(
                    saved.objectTypeId(), saved.text(), saved.where(), saved.sort(), page, size
            ));
        }
        // WHONTO-38 Task 4/5：STATIC 成员按解析者画像行过滤 + 出口遮蔽。
        // 可见成员计数/分页都以过滤后的全集为准（不可见成员"物理不存在"）。
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, userId);
        List<ObjectRecord> allMembers = runtimeMapper.findActiveObjectSetMembers(projectId, id, Integer.MAX_VALUE, 0);
        Map<UUID, Set<UUID>> markingsByObject = profile.rowFilterNeeded()
                ? markingsByObject(projectId, allMembers) : Map.of();
        List<ObjectRecordSummary> visibleMembers = allMembers.stream()
                .filter(record -> RowVisibilityFilter.visible(
                        markingsByObject.getOrDefault(record.getId(), Set.of()), profile))
                .map(record -> recordSummary(record, profile))
                .toList();
        long total = visibleMembers.size();
        int pages = total == 0 ? 0 : (int) (((total - 1) / size) + 1);
        long offset = (long) page * size;
        List<ObjectRecordSummary> items = visibleMembers.stream()
                .skip(offset).limit(size).toList();
        return new ObjectPage(items, page, size, total, pages);
    }

    /** STATIC 成员标记批量装载（objectIds 非空才查——空列表无法拼合法 IN 谓词）。 */
    private Map<UUID, Set<UUID>> markingsByObject(UUID projectId, List<ObjectRecord> members) {
        Map<UUID, Set<UUID>> markings = new java.util.HashMap<>();
        if (members.isEmpty()) {
            return markings;
        }
        for (ObjectMarking marking : runtimeMapper.findObjectMarkings(
                projectId, members.stream().map(ObjectRecord::getId).toList())) {
            markings.computeIfAbsent(marking.getObjectRecordId(), ignored -> new java.util.HashSet<>())
                    .add(marking.getMarkingId());
        }
        return markings;
    }

    @Transactional
    public void delete(UUID projectId, UUID id) {
        UUID userId = requireAccess(projectId);
        ObjectSet set = runtimeMapper.findObjectSet(projectId, id)
                .orElseThrow(() -> new AppException("OBJECT_SET_NOT_FOUND", "Object set not found"));
        ProjectRole role = authorization.roleFor(projectId, userId);
        if (!userId.equals(set.getOwnerId()) && role != ProjectRole.PROJECT_ADMIN) {
            throw new AppException("PROJECT_FORBIDDEN", "Only the owner or a project administrator can delete this object set");
        }
        runtimeMapper.deleteObjectSet(projectId, id);
        audit.record(projectId, userId, "OBJECT_SET_DELETED", "object_set", id.toString(), "{}");
    }

    private List<UUID> capture(ValidatedObjectQuery query, RowVisibilityFilter.Fragment filter) {
        ObjectPage first = fallback.search(copy(query, 0, 200), filter);
        if (first.totalElements() > MAX_STATIC_MEMBERS) {
            throw new AppException("OBJECT_SET_MEMBER_LIMIT", "Static object sets are limited to 5000 members");
        }
        List<UUID> ids = new ArrayList<>();
        ids.addAll(first.items().stream().map(ObjectRecordSummary::id).toList());
        for (int page = 1; page < first.totalPages(); page++) {
            ids.addAll(fallback.search(copy(query, page, 200), filter).items().stream().map(ObjectRecordSummary::id).toList());
        }
        return List.copyOf(ids);
    }

    private ValidatedObjectQuery copy(ValidatedObjectQuery query, int page, int size) {
        return new ValidatedObjectQuery(query.projectId(), query.objectTypeId(), query.text(), query.where(),
                query.sort(), page, size, query.properties());
    }

    private ObjectQueryRequest normalized(ValidatedObjectQuery query, int page, int size) {
        return new ObjectQueryRequest(query.objectTypeId(), query.text(), query.where(), query.sort(), page, size);
    }

    private UUID requireAccess(UUID projectId) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        return CurrentUserContext.requireUserId();
    }

    private ObjectSet visible(UUID projectId, UUID id, UUID userId) {
        return runtimeMapper.findVisibleObjectSet(projectId, id, userId)
                .orElseThrow(() -> new AppException("OBJECT_SET_NOT_FOUND", "Object set not found"));
    }

    /**
     * WHONTO-38 Task 5：STATIC 集的 memberCount 按查看者画像修正——不可见成员
     * "物理不存在"，否则摘要计数与 resolve total 不一致会泄露隐藏行的存在。
     * rowFilterNeeded=false 直通计数查询，零额外开销。
     */
    private long memberCount(ObjectSet set, DataAccessProfile profile) {
        if (!"STATIC".equals(set.getMode())) {
            return 0;
        }
        long total = runtimeMapper.countActiveObjectSetMembers(set.getProjectId(), set.getId());
        if (!profile.rowFilterNeeded()) {
            return total;
        }
        return visibleMemberIds(set.getProjectId(), set.getId(), profile).size();
    }

    /** STATIC 集可见成员 id（批量查标记一次后内存判定）；与 resolve 的过滤语义同源。 */
    private List<UUID> visibleMemberIds(UUID projectId, UUID setId, DataAccessProfile profile) {
        List<ObjectRecord> members = runtimeMapper.findActiveObjectSetMembers(projectId, setId, Integer.MAX_VALUE, 0);
        Map<UUID, Set<UUID>> markingsByObject = markingsByObject(projectId, members);
        return members.stream()
                .filter(record -> RowVisibilityFilter.visible(
                        markingsByObject.getOrDefault(record.getId(), Set.of()), profile))
                .map(ObjectRecord::getId)
                .toList();
    }

    private ObjectSetSummary summary(ObjectSet set, long members) {
        return new ObjectSetSummary(set.getId(), set.getProjectId(), set.getObjectTypeId(), set.getName(),
                set.getDescription(), set.getMode(), set.getVisibility(), set.getOwnerId(), readQuery(set.getQueryJson()),
                members, set.getCreatedAt(), set.getUpdatedAt());
    }

    private ObjectRecordSummary recordSummary(ObjectRecord record, DataAccessProfile profile) {
        return new ObjectRecordSummary(record.getId(), record.getObjectTypeId(), record.getPrimaryKey(),
                ObjectQueryService.encodeObjectKey(record.getPrimaryKey()),
                propertySanitizer.sanitizeProperties(readJson(record.getEffectiveProperties()), profile),
                record.getObjectVersion(), record.getOntologyVersionId(), record.getSourceVersion(),
                record.getCreatedAt(), record.getUpdatedAt());
    }

    private String write(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Object set query cannot be serialized", exception); }
    }
    private ObjectQueryRequest readQuery(String value) {
        try { return objectMapper.readValue(value, ObjectQueryRequest.class); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Stored object set query is invalid", exception); }
    }
    private JsonNode readJson(String value) {
        try { return objectMapper.readTree(value == null ? "{}" : value); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Stored object properties are invalid", exception); }
    }
    private String upper(String value) { return value == null ? "" : value.trim().toUpperCase(Locale.ROOT); }
    private String trim(String value, int max) {
        if (value == null || value.isBlank()) return null;
        String result = value.trim();
        if (result.length() > max) throw new AppException("OBJECT_SET_REQUEST_INVALID", "Object set description is too long");
        return result;
    }
}
