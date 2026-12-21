package com.mgdaas.whartonto.authz.service;

import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.DataPermissionMe;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.GrantEntry;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MemberGrantDetail;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MemberGrantPutRequest;
import com.mgdaas.whartonto.authz.api.DataPermissionDtos.MemberGrantSummary;
import com.mgdaas.whartonto.authz.mapper.DataPermissionMapper;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.model.MemberDataGrant;
import com.mgdaas.whartonto.authz.model.MemberMarkingClearance;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.project.mapper.ProjectMapper;
import com.mgdaas.whartonto.project.model.ProjectMember;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * WHONTO-38 Task 9：成员数据授权管理 + me 简档。
 *
 * <p>PUT members/{userId} 为全量替换（幂等）：事务内删除该用户两表行 → 校验引用 → 批插新配置
 * → evictProject → 审计 MEMBER_DATA_GRANT_UPSERTED（全量摘要）+ MEMBER_CLEARANCE_GRANTED/REVOKED（diff）。
 */
@Service
public class MemberGrantService {

    private static final Set<String> GRANT_TYPES = Set.of(
            "OBJECT_TYPE_DENY", "PROPERTY_VIEW_DENY", "PROPERTY_EDIT_DENY", "ACTION_APPLY_DENY"
    );

    private final DataPermissionMapper mapper;
    private final ProjectMapper projectMapper;
    private final OntologyMapper ontologyMapper;
    private final ActionMapper actionMapper;
    private final ProjectAuthorizationService authorization;
    private final AuditEventService auditEventService;
    private final DataAccessEvaluator evaluator;
    private final MarkingCatalogService markingCatalogService;
    private final ObjectMapper objectMapper;

    public MemberGrantService(DataPermissionMapper mapper,
                              ProjectMapper projectMapper,
                              OntologyMapper ontologyMapper,
                              ActionMapper actionMapper,
                              ProjectAuthorizationService authorization,
                              AuditEventService auditEventService,
                              DataAccessEvaluator evaluator,
                              MarkingCatalogService markingCatalogService,
                              ObjectMapper objectMapper) {
        this.mapper = mapper;
        this.projectMapper = projectMapper;
        this.ontologyMapper = ontologyMapper;
        this.actionMapper = actionMapper;
        this.authorization = authorization;
        this.auditEventService = auditEventService;
        this.evaluator = evaluator;
        this.markingCatalogService = markingCatalogService;
        this.objectMapper = objectMapper;
    }

    public List<MemberGrantSummary> listMembers(UUID projectId) {
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        Map<UUID, Long> grantCounts = mapper.findGrantsByProject(projectId).stream()
                .collect(Collectors.groupingBy(MemberDataGrant::getUserId, Collectors.counting()));
        Map<UUID, Long> clearanceCounts = mapper.findClearancesByProject(projectId).stream()
                .collect(Collectors.groupingBy(MemberMarkingClearance::getUserId, Collectors.counting()));
        return projectMapper.findMembersByProjectId(projectId).stream()
                .map(member -> new MemberGrantSummary(
                        member.getUserId(),
                        member.getUsername(),
                        member.getDisplayName(),
                        member.getRole(),
                        grantCounts.getOrDefault(member.getUserId(), 0L),
                        clearanceCounts.getOrDefault(member.getUserId(), 0L)
                ))
                .toList();
    }

    public MemberGrantDetail getMember(UUID projectId, UUID userId) {
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        requireProjectMember(projectId, userId);
        return loadDetail(projectId, userId);
    }

    @Transactional
    public MemberGrantDetail replaceGrants(UUID projectId, UUID userId, MemberGrantPutRequest request) {
        UUID actorId = CurrentUserContext.requireUserId();
        authorization.requirePermission(projectId, ProjectPermission.MEMBER_MANAGE);
        ProjectMember member = requireProjectMember(projectId, userId);
        validateGrants(projectId, request.grants());
        for (UUID markingId : distinct(request.clearanceMarkingIds())) {
            markingCatalogService.requireReferencedMarking(projectId, markingId);
        }

        // diff 基线：替换前 clearance 集
        Set<UUID> oldClearanceIds = mapper.findClearancesByProjectAndUser(projectId, userId).stream()
                .map(MemberMarkingClearance::getMarkingId)
                .collect(Collectors.toCollection(HashSet::new));
        Set<UUID> newClearanceIds = new HashSet<>(request.clearanceMarkingIds());

        mapper.deleteGrantsByUser(projectId, userId);
        mapper.deleteClearancesByUser(projectId, userId);

        LocalDateTime now = LocalDateTime.now();
        for (GrantEntry entry : request.grants()) {
            MemberDataGrant grant = new MemberDataGrant();
            grant.setId(UUID.randomUUID());
            grant.setProjectId(projectId);
            grant.setUserId(userId);
            grant.setObjectTypeId(entry.objectTypeId());
            grant.setPropertyId(entry.propertyId());
            grant.setActionTypeId(entry.actionTypeId());
            grant.setGrantType(entry.grantType());
            grant.setReason(request.reason());
            grant.setCreatedBy(actorId);
            grant.setCreatedAt(now);
            mapper.insertGrant(grant);
        }
        for (UUID markingId : distinct(request.clearanceMarkingIds())) {
            MemberMarkingClearance clearance = new MemberMarkingClearance();
            clearance.setId(UUID.randomUUID());
            clearance.setProjectId(projectId);
            clearance.setUserId(userId);
            clearance.setMarkingId(markingId);
            clearance.setGrantedBy(actorId);
            clearance.setGrantedAt(now);
            clearance.setReason(request.reason());
            mapper.insertClearance(clearance);
        }

        evaluator.evictProject(projectId);

        auditEventService.record(projectId, actorId, "MEMBER_DATA_GRANT_UPSERTED", "member_data_grant",
                userId.toString(), payload(Map.of(
                        "username", member.getUsername() == null ? "" : member.getUsername(),
                        "grants", request.grants(),
                        "clearanceMarkingIds", new ArrayList<>(newClearanceIds)
                )));
        for (UUID granted : newClearanceIds) {
            if (!oldClearanceIds.contains(granted)) {
                auditEventService.record(projectId, actorId, "MEMBER_CLEARANCE_GRANTED", "member_marking_clearance",
                        userId.toString(), payload(Map.of("markingId", granted)));
            }
        }
        for (UUID revoked : oldClearanceIds) {
            if (!newClearanceIds.contains(revoked)) {
                auditEventService.record(projectId, actorId, "MEMBER_CLEARANCE_REVOKED", "member_marking_clearance",
                        userId.toString(), payload(Map.of("markingId", revoked)));
            }
        }
        return loadDetail(projectId, userId);
    }

    /**
     * me 简档：当前用户有效 profile（Task 10 前端契约 camelCase 字段）。
     *
     * <p>仅要求是项目成员（任意角色）：前端须为 ANALYST/VIEWER/ONTOLOGY_EDITOR 门控对象浏览器与动作弹窗，
     * deny 集只能从此端点取得。roleFor 对非成员抛 PROJECT_FORBIDDEN，即所需的对外来者 403 语义；
     * 返回的始终是调用者自己的 deny 集，无跨用户数据，服务端判定（行可见性/属性脱敏）与本端点无关。
     */
    public DataPermissionMe me(UUID projectId) {
        UUID userId = CurrentUserContext.requireUserId();
        authorization.roleFor(projectId, userId);
        DataAccessProfile profile = evaluator.profile(projectId, userId);
        return new DataPermissionMe(
                profile.unrestricted(),
                sorted(profile.objectTypeDenies()),
                sorted(profile.propertyViewDenyCodes()),
                sorted(profile.propertyEditDenies()),
                sorted(profile.actionApplyDenies()),
                // unrestricted 时 accessibleMarkingIds 为 null 语义：报空集（前端只关心受限于否）
                profile.accessibleMarkingIds() == null ? List.of() : sorted(profile.accessibleMarkingIds()),
                sorted(profile.allMarkingIds())
        );
    }

    private <T extends Comparable<T>> List<T> sorted(Set<T> values) {
        return values == null ? List.of() : values.stream().sorted().toList();
    }

    private MemberGrantDetail loadDetail(UUID projectId, UUID userId) {
        List<GrantEntry> grants = mapper.findGrantsByProjectAndUser(projectId, userId).stream()
                .map(grant -> new GrantEntry(
                        grant.getGrantType(), grant.getObjectTypeId(), grant.getPropertyId(), grant.getActionTypeId()))
                .toList();
        List<UUID> clearanceIds = mapper.findClearancesByProjectAndUser(projectId, userId).stream()
                .map(MemberMarkingClearance::getMarkingId)
                .toList();
        return new MemberGrantDetail(userId, grants, clearanceIds);
    }

    private ProjectMember requireProjectMember(UUID projectId, UUID userId) {
        return projectMapper.findMember(projectId, userId)
                .orElseThrow(() -> new AppException("PROJECT_MEMBER_NOT_FOUND", "Project member not found: " + userId));
    }

    private void validateGrants(UUID projectId, List<GrantEntry> grants) {
        for (GrantEntry entry : grants) {
            if (entry.grantType() == null || !GRANT_TYPES.contains(entry.grantType())) {
                throw new AppException("GRANT_ENTRY_INVALID", "Unsupported grant type: " + entry.grantType());
            }
            switch (entry.grantType()) {
                case "OBJECT_TYPE_DENY" -> {
                    if (entry.objectTypeId() == null) {
                        throw new AppException("GRANT_ENTRY_INVALID", "OBJECT_TYPE_DENY requires objectTypeId");
                    }
                    if (ontologyMapper.findObjectType(projectId, entry.objectTypeId()).isEmpty()) {
                        throw new AppException("REFERENCED_OBJECT_TYPE_NOT_FOUND",
                                "Referenced object type not found: " + entry.objectTypeId());
                    }
                }
                case "PROPERTY_VIEW_DENY", "PROPERTY_EDIT_DENY" -> {
                    if (entry.propertyId() == null) {
                        throw new AppException("GRANT_ENTRY_INVALID", entry.grantType() + " requires propertyId");
                    }
                    if (ontologyMapper.findProperty(projectId, entry.propertyId()).isEmpty()) {
                        throw new AppException("REFERENCED_PROPERTY_NOT_FOUND",
                                "Referenced property not found: " + entry.propertyId());
                    }
                }
                case "ACTION_APPLY_DENY" -> {
                    if (entry.actionTypeId() == null) {
                        throw new AppException("GRANT_ENTRY_INVALID", "ACTION_APPLY_DENY requires actionTypeId");
                    }
                    if (actionMapper.findActionType(projectId, entry.actionTypeId()).isEmpty()) {
                        throw new AppException("REFERENCED_ACTION_TYPE_NOT_FOUND",
                                "Referenced action type not found: " + entry.actionTypeId());
                    }
                }
                default -> {
                }
            }
        }
    }

    private List<UUID> distinct(List<UUID> ids) {
        return ids == null ? List.of() : ids.stream().distinct().toList();
    }

    String payload(Map<String, ?> values) {
        try {
            return objectMapper.writeValueAsString(values == null ? Map.of() : values);
        } catch (Exception exception) {
            return "{}";
        }
    }
}
