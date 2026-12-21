package com.mgdaas.whartonto.authz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.ObjectMarkingRemovalResult;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.ObjectMarkingRequest;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.ObjectMarkingResult;
import com.mgdaas.whartonto.authz.mapper.DataPermissionMapper;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * WHONTO-38 Task 9：手动打标（ADMIN 操作，MEMBER_MANAGE）。
 *
 * <p>POST 为逐行 UPSERT：无论既有行来源（RULE/MANUAL）都覆盖为 source='MANUAL'、
 * marking_rule_id=NULL（与规则侧 source&lt;&gt;'MANUAL' 守卫互补，手动标永不被规则覆盖）。
 * DELETE 直接删行（含 RULE 来源）。对象只校验存在于项目内——管理员本就不受行可见性约束。
 */
@Service
public class ObjectMarkingService {

    private final DataPermissionMapper mapper;
    private final RuntimeMapper runtimeMapper;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final DataAccessEvaluator evaluator;
    private final MarkingCatalogService markingCatalogService;
    private final ObjectMapper objectMapper;

    public ObjectMarkingService(DataPermissionMapper mapper,
                                RuntimeMapper runtimeMapper,
                                ProjectAuthorizationService authorization,
                                AuditEventService auditEventService,
                                DataAccessEvaluator evaluator,
                                MarkingCatalogService markingCatalogService,
                                ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.runtimeMapper = runtimeMapper;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.evaluator = evaluator;
        this.markingCatalogService = markingCatalogService;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public ObjectMarkingResult apply(UUID projectId, ObjectMarkingRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        markingCatalogService.requireReferencedMarking(projectId, request.markingId());
        List<UUID> objectIds = request.objectIds().stream().distinct().toList();
        Set<UUID> existingIds = requireObjectsInProject(projectId, objectIds);

        LocalDateTime now = LocalDateTime.now();
        for (UUID objectId : objectIds) {
            ObjectMarking marking = new ObjectMarking();
            marking.setId(UUID.randomUUID());
            marking.setProjectId(projectId);
            marking.setObjectRecordId(objectId);
            marking.setMarkingId(request.markingId());
            marking.setSource("MANUAL");
            marking.setMarkingRuleId(null);
            marking.setGrantedReason(request.reason());
            marking.setCreatedBy(actorId);
            marking.setCreatedAt(now);
            mapper.upsertManualObjectMarking(marking);
        }
        evaluator.evictProject(projectId);
        auditEventService.record(projectId, actorId, "OBJECT_MARKING_APPLIED", "object_marking",
                request.markingId().toString(), payload(Map.of(
                        "markingId", request.markingId(),
                        "objectIds", objectIds,
                        "source", "MANUAL",
                        "applied", objectIds.size()
                )));
        return new ObjectMarkingResult(objectIds.size());
    }

    @Transactional
    public ObjectMarkingRemovalResult remove(UUID projectId, ObjectMarkingRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        markingCatalogService.requireReferencedMarking(projectId, request.markingId());
        List<UUID> objectIds = request.objectIds().stream().distinct().toList();
        requireObjectsInProject(projectId, objectIds);

        int removed = 0;
        for (UUID objectId : objectIds) {
            removed += mapper.deleteObjectMarking(projectId, objectId, request.markingId());
        }
        evaluator.evictProject(projectId);
        auditEventService.record(projectId, actorId, "OBJECT_MARKING_REMOVED", "object_marking",
                request.markingId().toString(), payload(Map.of(
                        "markingId", request.markingId(),
                        "objectIds", objectIds,
                        "removed", removed
                )));
        return new ObjectMarkingRemovalResult(removed);
    }

    /** 校验对象存在于项目内（不校验可见性：手动打标是 ADMIN 操作，管理员不受限）。返回存在的 id 集。 */
    private Set<UUID> requireObjectsInProject(UUID projectId, List<UUID> objectIds) {
        List<ObjectRecord> found = runtimeMapper.findObjectsByIds(projectId, objectIds);
        Set<UUID> foundIds = found.stream().map(ObjectRecord::getId).collect(Collectors.toCollection(LinkedHashSet::new));
        List<UUID> missing = objectIds.stream().filter(id -> !foundIds.contains(id)).toList();
        if (!missing.isEmpty()) {
            throw new AppException("OBJECT_MARKING_REQUEST_INVALID",
                    "Objects not found in project: " + missing.stream().limit(5).toList());
        }
        return foundIds;
    }

    String payload(Map<String, ?> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? Map.of() : values);
        } catch (Exception exception) {
            return "{}";
        }
    }
}
