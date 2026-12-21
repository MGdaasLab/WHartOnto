package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.model.ObjectMarking;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.PropertyOutputSanitizer;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.ObjectRecordSummary;
import com.mgdaas.whartonto.runtime.api.ObjectTraversalRequest;
import com.mgdaas.whartonto.runtime.api.ObjectTraversalResult;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectLinkGroupRow;
import com.mgdaas.whartonto.runtime.model.ObjectLinkRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectTraversalService {
    private final RuntimeMapper runtimeMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService authorization;
    private final ObjectQueryService objectQueryService;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final PropertyOutputSanitizer propertySanitizer;
    private final ObjectMapper objectMapper;

    public ObjectTraversalService(RuntimeMapper runtimeMapper, OntologyMapper ontologyMapper,
                                  ProjectAuthorizationService authorization, ObjectQueryService objectQueryService,
                                  DataAccessEvaluator dataAccessEvaluator,
                                  PropertyOutputSanitizer propertySanitizer,
                                  ObjectMapper objectMapper) {
        this.runtimeMapper = runtimeMapper;
        this.ontologyMapper = ontologyMapper;
        this.authorization = authorization;
        this.objectQueryService = objectQueryService;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.propertySanitizer = propertySanitizer;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ObjectTraversalResult traverse(UUID projectId, ObjectTraversalRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        if (request == null || request.objectTypeId() == null || request.objectKey() == null) {
            throw new AppException("OBJECT_TRAVERSAL_INVALID", "Starting object is required");
        }
        int maxDepth = request.maxDepth() == null ? 1 : request.maxDepth();
        int maxNodes = request.maxNodes() == null ? 100 : request.maxNodes();
        if (maxDepth < 1 || maxDepth > 3 || maxNodes < 1 || maxNodes > 500) {
            throw new AppException("OBJECT_TRAVERSAL_INVALID", "Traversal depth or node limit is invalid");
        }
        String direction = request.direction() == null ? "BOTH" : request.direction().trim().toUpperCase(Locale.ROOT);
        if (!Set.of("BOTH", "OUTGOING", "INCOMING").contains(direction)) {
            throw new AppException("OBJECT_LINK_DIRECTION_INVALID", "Object link direction is invalid");
        }
        Set<UUID> linkTypes = new LinkedHashSet<>(request.linkTypeIds() == null ? List.of() : request.linkTypeIds());
        linkTypes.forEach(linkTypeId -> ontologyMapper.findLinkType(projectId, linkTypeId)
                .orElseThrow(() -> new AppException("ONTOLOGY_LINK_TYPE_NOT_FOUND", "Link type not found")));

        ObjectRecordSummary start = objectQueryService.get(projectId, request.objectTypeId(), request.objectKey());
        // WHONTO-38 Task 4：traversal 节点出口遮蔽（start 节点已由 get 遮蔽）
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, CurrentUserContext.requireUserId());
        // groups 是起点的一跳邻居规模，用于前端「关系类型 + 精确计数」与聚合展开：
        // 在 BFS/maxNodes 截断前按（关系类型 × 邻居对象类型 × 方向）聚合，行可见性由 SQL filter 生效。
        List<ObjectTraversalResult.TraversalGroup> groups = loadGroups(projectId, start.id(), direction, linkTypes, profile);
        List<ObjectTraversalResult.TraversalNode> nodes = new ArrayList<>();
        List<ObjectTraversalResult.TraversalEdge> edges = new ArrayList<>();
        nodes.add(new ObjectTraversalResult.TraversalNode(0, start));
        Set<UUID> visited = new LinkedHashSet<>();
        Set<UUID> edgeIds = new LinkedHashSet<>();
        visited.add(start.id());
        LinkedHashMap<UUID, ObjectRecordSummary> frontier = new LinkedHashMap<>();
        frontier.put(start.id(), start);
        boolean truncated = false;
        int reachedDepth = 0;

        for (int depth = 1; depth <= maxDepth && !frontier.isEmpty() && !truncated; depth++) {
            // WHONTO-38 Task 5：本跳先装载全部边行，再对唯一邻居 id 集合批量查 markings 一次，
            // 不可见邻居"物理不存在"：不入结果、不产边、不展开、也不消耗节点预算。
            // rowFilterNeeded=false（admin/零配置/全集 clearance）直通，零额外查询。
            Map<UUID, List<ObjectLinkRow>> rowsByCurrent = new LinkedHashMap<>();
            Set<UUID> neighborIds = new LinkedHashSet<>();
            for (UUID currentId : frontier.keySet()) {
                List<ObjectLinkRow> rows = runtimeMapper.findObjectLinkPage(projectId, currentId, direction, null, 501, 0);
                rowsByCurrent.put(currentId, rows);
                for (ObjectLinkRow row : rows) {
                    if (!linkTypes.isEmpty() && !linkTypes.contains(row.getLinkTypeId())) continue;
                    neighborIds.add(row.getNeighborId());
                }
            }
            Map<UUID, Set<UUID>> hopMarkings = profile.rowFilterNeeded() && !neighborIds.isEmpty()
                    ? loadMarkings(projectId, neighborIds) : Map.of();
            LinkedHashMap<UUID, ObjectRecordSummary> next = new LinkedHashMap<>();
            for (Map.Entry<UUID, List<ObjectLinkRow>> entry : rowsByCurrent.entrySet()) {
                UUID currentId = entry.getKey();
                for (ObjectLinkRow row : entry.getValue()) {
                    if (!linkTypes.isEmpty() && !linkTypes.contains(row.getLinkTypeId())) continue;
                    if (!RowVisibilityFilter.visible(hopMarkings.getOrDefault(row.getNeighborId(), Set.of()), profile)) {
                        continue;
                    }
                    if (!visited.contains(row.getNeighborId()) && nodes.size() >= maxNodes) {
                        truncated = true;
                        break;
                    }
                    UUID source = "INCOMING".equals(row.getDirection()) ? row.getNeighborId() : currentId;
                    UUID target = "INCOMING".equals(row.getDirection()) ? currentId : row.getNeighborId();
                    if (edgeIds.add(row.getLinkId())) {
                        edges.add(new ObjectTraversalResult.TraversalEdge(row.getLinkId(), row.getLinkTypeId(), source, target));
                    }
                    if (visited.add(row.getNeighborId())) {
                        ObjectRecordSummary neighbor = summary(row, profile);
                        nodes.add(new ObjectTraversalResult.TraversalNode(depth, neighbor));
                        next.put(neighbor.id(), neighbor);
                        reachedDepth = depth;
                    }
                }
                if (truncated) break;
            }
            frontier = next;
        }
        return new ObjectTraversalResult(List.copyOf(nodes), List.copyOf(edges), reachedDepth, truncated, groups);
    }

    /** 起点一跳邻居分组计数；linkTypes 白名单为空表示不过滤。 */
    private List<ObjectTraversalResult.TraversalGroup> loadGroups(UUID projectId, UUID objectId, String direction,
                                                                  Set<UUID> linkTypes, DataAccessProfile profile) {
        List<ObjectLinkGroupRow> rows = runtimeMapper.countObjectLinkGroups(projectId, objectId, direction, null,
                RowVisibilityFilter.sqlFragment(profile).orElse(null));
        List<ObjectTraversalResult.TraversalGroup> groups = new ArrayList<>(rows.size());
        for (ObjectLinkGroupRow row : rows) {
            if (!linkTypes.isEmpty() && !linkTypes.contains(row.getLinkTypeId())) continue;
            groups.add(new ObjectTraversalResult.TraversalGroup(row.getLinkTypeId(), row.getNeighborObjectTypeId(),
                    row.getDirection(), (int) row.getNeighborCount()));
        }
        return List.copyOf(groups);
    }

    /** BFS 每跳批量装载邻居标记（调用方保证 neighborIds 非空）。 */
    private Map<UUID, Set<UUID>> loadMarkings(UUID projectId, Set<UUID> neighborIds) {
        Map<UUID, Set<UUID>> markings = new java.util.HashMap<>();
        for (ObjectMarking marking : runtimeMapper.findObjectMarkings(projectId, List.copyOf(neighborIds))) {
            markings.computeIfAbsent(marking.getObjectRecordId(), ignored -> new java.util.HashSet<>())
                    .add(marking.getMarkingId());
        }
        return markings;
    }

    private ObjectRecordSummary summary(ObjectLinkRow row, DataAccessProfile profile) {
        return new ObjectRecordSummary(row.getNeighborId(), row.getNeighborObjectTypeId(), row.getNeighborPrimaryKey(),
                ObjectQueryService.encodeObjectKey(row.getNeighborPrimaryKey()),
                propertySanitizer.sanitizeProperties(read(row.getNeighborProperties()), profile),
                row.getNeighborObjectVersion(), row.getNeighborOntologyVersionId(), row.getNeighborSourceVersion(),
                row.getNeighborCreatedAt(), row.getNeighborUpdatedAt());
    }

    private JsonNode read(String value) {
        try { return objectMapper.readTree(value == null ? "{}" : value); }
        catch (JsonProcessingException exception) { throw new IllegalStateException("Stored object properties are invalid", exception); }
    }
}
