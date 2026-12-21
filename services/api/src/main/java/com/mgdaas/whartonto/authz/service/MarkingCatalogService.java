package com.mgdaas.whartonto.authz.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MarkingRequest;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MarkingUpdateRequest;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MarkingView;
import com.mgdaas.whartonto.authz.mapper.DataPermissionMapper;
import com.mgdaas.whartonto.authz.model.SecurityMarking;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * WHONTO-38 Task 9：安全标记目录管理。
 *
 * <p>DELETE 语义：被 object_marking / marking_rule 引用 → 409 MARKING_IN_USE；
 * 仅被 clearance 引用 → 显式级联删除 clearance 行（PG 侧本有 FK 级联，H2 镜像无外键，
 * 服务层统一显式删，两方言行为一致）。
 */
@Service
public class MarkingCatalogService {

    private static final DateTimeFormatter ISO = DateTimeFormatter.ISO_LOCAL_DATE_TIME;

    private final DataPermissionMapper mapper;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final DataAccessEvaluator evaluator;
    private final ObjectMapper objectMapper;

    public MarkingCatalogService(DataPermissionMapper mapper,
                                 ProjectAuthorizationService authorization,
                                 AuditEventService auditEventService,
                                 DataAccessEvaluator evaluator,
                                 ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.evaluator = evaluator;
        this.objectMapper = objectMapper;
    }

    public List<MarkingView> list(UUID projectId) {
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        return mapper.findMarkingsByProject(projectId).stream()
                .map(MarkingCatalogService::toView)
                .toList();
    }

    @Transactional
    public MarkingView create(UUID projectId, MarkingRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        String code = request.code().trim();
        if (mapper.findMarkingByCode(projectId, code) != null) {
            throw new AppException("MARKING_CODE_EXISTS", "Marking code already exists in project: " + code);
        }
        SecurityMarking marking = new SecurityMarking();
        marking.setId(UUID.randomUUID());
        marking.setProjectId(projectId);
        marking.setCode(code);
        marking.setName(request.name().trim());
        marking.setDescription(request.description());
        marking.setColor(request.color());
        marking.setCreatedBy(actorId);
        marking.setCreatedAt(LocalDateTime.now());
        marking.setUpdatedAt(marking.getCreatedAt());
        mapper.insertMarking(marking);
        auditEventService.record(projectId, actorId, "MARKING_CREATED", "security_marking",
                marking.getId().toString(), payload(Map.of("code", code, "name", marking.getName())));
        evaluator.evictProject(projectId);
        return toView(marking);
    }

    @Transactional
    public MarkingView update(UUID projectId, UUID markingId, MarkingUpdateRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        SecurityMarking marking = requireMarking(projectId, markingId);
        marking.setName(request.name().trim());
        marking.setDescription(request.description());
        marking.setColor(request.color());
        mapper.updateMarking(projectId, markingId, marking.getName(), marking.getDescription(), marking.getColor());
        auditEventService.record(projectId, actorId, "MARKING_UPDATED", "security_marking",
                markingId.toString(), payload(Map.of("code", marking.getCode(), "name", marking.getName())));
        // 目录展示字段变更不改变判定输入，但保持「写后失效」一致性
        evaluator.evictProject(projectId);
        return toView(requireMarking(projectId, markingId));
    }

    @Transactional
    public void delete(UUID projectId, UUID markingId) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        SecurityMarking marking = requireMarking(projectId, markingId);
        if (mapper.countObjectMarkingsByMarking(projectId, markingId) > 0
                || mapper.countRulesByMarking(projectId, markingId) > 0) {
            throw new AppException("MARKING_IN_USE",
                    "Marking is referenced by object markings or rules: " + marking.getCode());
        }
        // H2 镜像无 FK：显式级联 clearance（PG 侧冗余但无害）
        mapper.deleteClearancesByMarking(projectId, markingId);
        mapper.deleteMarking(projectId, markingId);
        auditEventService.record(projectId, actorId, "MARKING_DELETED", "security_marking",
                markingId.toString(), payload(Map.of("code", marking.getCode())));
        evaluator.evictProject(projectId);
    }

    SecurityMarking requireMarking(UUID projectId, UUID markingId) {
        SecurityMarking marking = mapper.findMarking(projectId, markingId);
        if (marking == null) {
            throw new AppException("MARKING_NOT_FOUND", "Marking not found: " + markingId);
        }
        return marking;
    }

    /** 交叉引用场景（规则/授权/手动打标引用了不存在的 marking）——400 而非 404。 */
    SecurityMarking requireReferencedMarking(UUID projectId, UUID markingId) {
        SecurityMarking marking = mapper.findMarking(projectId, markingId);
        if (marking == null) {
            throw new AppException("REFERENCED_MARKING_NOT_FOUND", "Referenced marking not found: " + markingId);
        }
        return marking;
    }

    static MarkingView toView(SecurityMarking marking) {
        return new MarkingView(
                marking.getId(),
                marking.getCode(),
                marking.getName(),
                marking.getDescription(),
                marking.getColor(),
                marking.getCreatedAt() == null ? null : ISO.format(marking.getCreatedAt()),
                marking.getUpdatedAt() == null ? null : ISO.format(marking.getUpdatedAt())
        );
    }

    String payload(Map<String, ?> values) {
        Map<String, Object> ordered = new LinkedHashMap<>(values);
        try {
            return objectMapper.writeValueAsString(ordered);
        } catch (Exception exception) {
            return "{}";
        }
    }
}
