package com.mgdaas.whartonto.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.analysis.api.AnalysisContextSummary;
import com.mgdaas.whartonto.analysis.api.CreateAnalysisContextRequest;
import com.mgdaas.whartonto.analysis.mapper.AnalysisMapper;
import com.mgdaas.whartonto.analysis.model.AnalysisContext;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectSet;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import com.mgdaas.whartonto.runtime.service.AdvancedObjectQueryService;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

@Service
public class AnalysisContextService {
    private static final int RECENT_LIMIT_DEFAULT = 20;
    private static final int RECENT_LIMIT_MAX = 50;

    private final AnalysisMapper analysisMapper;
    private final RuntimeMapper runtimeMapper;
    private final AdvancedObjectQueryService queryService;
    private final ProjectAuthorizationService authorization;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final AuditEventService audit;
    private final ObjectMapper objectMapper;

    public AnalysisContextService(AnalysisMapper analysisMapper, RuntimeMapper runtimeMapper,
                                  AdvancedObjectQueryService queryService,
                                  ProjectAuthorizationService authorization,
                                  DataAccessEvaluator dataAccessEvaluator,
                                  AuditEventService audit, ObjectMapper objectMapper) {
        this.analysisMapper = analysisMapper;
        this.runtimeMapper = runtimeMapper;
        this.queryService = queryService;
        this.authorization = authorization;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public AnalysisContextSummary create(UUID projectId, CreateAnalysisContextRequest request) {
        UUID userId = requireAccess(projectId);
        String sourceType = upper(request == null ? null : request.sourceType());
        if ("OBJECT_SET".equals(sourceType)) {
            return createFromObjectSet(projectId, userId, request);
        }
        if ("QUERY".equals(sourceType)) {
            return createFromQuery(projectId, userId, request);
        }
        throw new AppException("ANALYSIS_CONTEXT_REQUEST_INVALID", "sourceType must be OBJECT_SET or QUERY");
    }

    private AnalysisContextSummary createFromObjectSet(UUID projectId, UUID userId, CreateAnalysisContextRequest request) {
        if (request.objectSetId() == null) {
            throw new AppException("ANALYSIS_CONTEXT_REQUEST_INVALID", "objectSetId is required for OBJECT_SET source");
        }
        ObjectSet set = runtimeMapper.findVisibleObjectSet(projectId, request.objectSetId(), userId)
                .orElseThrow(() -> new AppException("ANALYSIS_CONTEXT_SOURCE_INVALID",
                        "Object set not found or not visible"));
        // WHONTO-38 Task 6:类型被拒 ⇒ 与"不存在"不可区分(同 ObjectQueryService.rowFilter 语义)
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, userId);
        if (!profile.typeVisible(set.getObjectTypeId())) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        ObjectPage resolved = resolveSet(projectId, set, profile);
        AnalysisContext context = baseContext(projectId, userId, set.getObjectTypeId());
        context.setSourceType("OBJECT_SET");
        context.setObjectSetId(set.getId());
        context.setSummaryJson(summary(resolved.totalElements(), "对象集「" + set.getName() + "」").toString());
        analysisMapper.insertAnalysisContext(context);
        audit.record(projectId, userId, "ANALYSIS_CONTEXT_CREATED", "analysis_context",
                context.getId().toString(), "{\"sourceType\":\"OBJECT_SET\"}");
        return summary(context, set.getName(), readQuery(set.getQueryJson()));
    }

    private AnalysisContextSummary createFromQuery(UUID projectId, UUID userId, CreateAnalysisContextRequest request) {
        if (request.query() == null || request.query().objectTypeId() == null) {
            throw new AppException("ANALYSIS_CONTEXT_REQUEST_INVALID", "query with objectTypeId is required for QUERY source");
        }
        ValidatedObjectQuery validated = queryService.validate(projectId, request.query());
        ObjectPage page = queryService.search(projectId, new ObjectQueryRequest(
                validated.objectTypeId(), validated.text(), validated.where(), validated.sort(), 0, 1
        ));
        ObjectNode summary = summary(page.totalElements(), describeQuery(validated));
        AnalysisContext context = baseContext(projectId, userId, validated.objectTypeId());
        context.setSourceType("QUERY");
        context.setQueryJson(write(new ObjectQueryRequest(
                validated.objectTypeId(), validated.text(), validated.where(), validated.sort(), 0, 50
        )));
        context.setSummaryJson(summary.toString());
        analysisMapper.insertAnalysisContext(context);
        audit.record(projectId, userId, "ANALYSIS_CONTEXT_CREATED", "analysis_context",
                context.getId().toString(), "{\"sourceType\":\"QUERY\"}");
        return summary(context, null, readQuery(context.getQueryJson()));
    }

    @Transactional(readOnly = true)
    public List<AnalysisContextSummary> listRecent(UUID projectId, Integer limit) {
        UUID userId = requireAccess(projectId);
        int bounded = limit == null ? RECENT_LIMIT_DEFAULT : Math.min(Math.max(limit, 1), RECENT_LIMIT_MAX);
        return analysisMapper.findRecentAnalysisContexts(projectId, userId, bounded).stream()
                .map(context -> summary(context, null, readQuery(context.getQueryJson())))
                .toList();
    }

    @Transactional(readOnly = true)
    public AnalysisContextSummary get(UUID projectId, UUID id) {
        requireAccess(projectId);
        AnalysisContext context = analysisMapper.findAnalysisContext(projectId, id)
                .orElseThrow(() -> new AppException("ANALYSIS_CONTEXT_NOT_FOUND", "Analysis context not found"));
        return summary(context, objectSetName(context), readQuery(context.getQueryJson()));
    }

    @Transactional
    public void markConsumed(UUID projectId, UUID id) {
        requireAccess(projectId);
        analysisMapper.markAnalysisContextConsumed(id, LocalDateTime.now());
    }

    @Transactional
    public void delete(UUID projectId, UUID id) {
        UUID userId = requireAccess(projectId);
        AnalysisContext context = analysisMapper.findAnalysisContext(projectId, id)
                .orElseThrow(() -> new AppException("ANALYSIS_CONTEXT_NOT_FOUND", "Analysis context not found"));
        if (!userId.equals(context.getCreatedBy())) {
            throw new AppException("PROJECT_FORBIDDEN", "Only the creator can delete this analysis context");
        }
        analysisMapper.deleteAnalysisContext(projectId, id);
        audit.record(projectId, userId, "ANALYSIS_CONTEXT_DELETED", "analysis_context", id.toString(), "{}");
    }

    /**
     * WHONTO-38 Task 6:上下文命中数按查看者画像修正。
     * DYNAMIC 经 queryService.search(AdvancedObjectQueryService 已注入行过滤);
     * STATIC 成员计数原为未过滤的 countActiveObjectSetMembers——受限用户会在摘要里看到
     * 未过滤计数,泄露隐藏行的存在;改为与 ObjectSetService.resolve 同源的内存过滤
     * (批量装载成员标记后按 visible() 判定)。rowFilterNeeded=false 直通计数,零额外开销。
     */
    private ObjectPage resolveSet(UUID projectId, ObjectSet set, DataAccessProfile profile) {
        if ("DYNAMIC".equals(set.getMode())) {
            ObjectQueryRequest saved = readQuery(set.getQueryJson());
            return queryService.search(projectId, new ObjectQueryRequest(
                    saved.objectTypeId(), saved.text(), saved.where(), saved.sort(), 0, 1
            ));
        }
        long total = runtimeMapper.countActiveObjectSetMembers(projectId, set.getId());
        if (profile.rowFilterNeeded()) {
            total = visibleMemberCount(projectId, set.getId(), profile);
        }
        return new ObjectPage(List.of(), 0, 1, total, 0);
    }

    /** STATIC 集可见成员数(批量查标记一次后内存判定);与 ObjectSetService 的过滤语义同源。 */
    private long visibleMemberCount(UUID projectId, UUID setId, DataAccessProfile profile) {
        List<com.mgdaas.whartonto.runtime.model.ObjectRecord> members =
                runtimeMapper.findActiveObjectSetMembers(projectId, setId, Integer.MAX_VALUE, 0);
        if (members.isEmpty()) {
            return 0;
        }
        java.util.Map<UUID, java.util.Set<UUID>> markingsByObject = new java.util.HashMap<>();
        for (ObjectMarking marking : runtimeMapper.findObjectMarkings(
                projectId, members.stream().map(com.mgdaas.whartonto.runtime.model.ObjectRecord::getId).toList())) {
            markingsByObject.computeIfAbsent(marking.getObjectRecordId(), ignored -> new java.util.HashSet<>())
                    .add(marking.getMarkingId());
        }
        return members.stream()
                .filter(member -> RowVisibilityFilter.visible(
                        markingsByObject.getOrDefault(member.getId(), java.util.Set.of()), profile))
                .count();
    }

    private String objectSetName(AnalysisContext context) {
        if (context.getObjectSetId() == null) {
            return null;
        }
        return runtimeMapper.findObjectSet(context.getProjectId(), context.getObjectSetId())
                .map(ObjectSet::getName)
                .orElse(null);
    }

    private AnalysisContext baseContext(UUID projectId, UUID userId, UUID objectTypeId) {
        AnalysisContext context = new AnalysisContext();
        context.setId(UUID.randomUUID());
        context.setProjectId(projectId);
        context.setObjectTypeId(objectTypeId);
        context.setCreatedBy(userId);
        LocalDateTime now = LocalDateTime.now();
        context.setCreatedAt(now);
        context.setExpiresAt(now.plusDays(7));
        return context;
    }

    private ObjectNode summary(long hitCount, String description) {
        ObjectNode node = objectMapper.createObjectNode();
        node.put("hitCount", hitCount);
        node.put("description", description);
        return node;
    }

    private String describeQuery(ValidatedObjectQuery query) {
        return "查询上下文 · " + (query.text() == null ? "无关键词" : "关键词 " + query.text());
    }

    private AnalysisContextSummary summary(AnalysisContext context, String objectSetName, ObjectQueryRequest query) {
        return new AnalysisContextSummary(
                context.getId(), context.getProjectId(), context.getSourceType(), context.getObjectSetId(),
                objectSetName, query, context.getObjectTypeId(), readTree(context.getSummaryJson()),
                context.getCreatedAt()
        );
    }

    private UUID requireAccess(UUID projectId) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.OBJECT_EXPLORE);
        return CurrentUserContext.requireUserId();
    }

    private String write(Object value) {
        try { return objectMapper.writeValueAsString(value); }
        catch (Exception exception) { throw new IllegalStateException("Analysis context cannot be serialized", exception); }
    }

    private ObjectQueryRequest readQuery(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(value);
            // Tolerate one layer of JSON-string double encoding: reads that do not apply the
            // JsonTypeHandler (e.g. RuntimeMapper object-set selects) return H2 JSON string
            // scalars wrapped in quotes; on PostgreSQL the node is already the raw object.
            if (node.isTextual()) {
                node = objectMapper.readTree(node.textValue());
            }
            return objectMapper.treeToValue(node, ObjectQueryRequest.class);
        }
        catch (Exception exception) { throw new IllegalStateException("Stored analysis context query is invalid", exception); }
    }

    private JsonNode readTree(String value) {
        try { return objectMapper.readTree(value == null ? "{}" : value); }
        catch (Exception exception) { throw new IllegalStateException("Stored analysis context summary is invalid", exception); }
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
