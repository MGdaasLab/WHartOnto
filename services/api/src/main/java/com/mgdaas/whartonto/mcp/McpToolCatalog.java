package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.action.api.ActionDtos;
import com.mgdaas.whartonto.action.service.ActionExecutionService;
import com.mgdaas.whartonto.action.service.ActionTypeService;
import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.analysis.service.ObjectAggregationService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.service.AuthService;
import com.mgdaas.whartonto.integration.api.CreateMappingRequest;
import com.mgdaas.whartonto.integration.api.LinkMappingRequest;
import com.mgdaas.whartonto.integration.api.MappingFieldRequest;
import com.mgdaas.whartonto.integration.api.TestDataSourceConnectionRequest;
import com.mgdaas.whartonto.integration.api.UpdateMappingDraftRequest;
import com.mgdaas.whartonto.integration.service.IntegrationService;
import com.mgdaas.whartonto.integration.service.MappingDraftService;
import com.mgdaas.whartonto.ontology.api.CreateBranchRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeRequest;
import com.mgdaas.whartonto.ontology.api.LinkTypeUpdateRequest;
import com.mgdaas.whartonto.ontology.api.ObjectTypeRequest;
import com.mgdaas.whartonto.ontology.api.PropertyRequest;
import com.mgdaas.whartonto.ontology.api.PropertyUpdateRequest;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.service.OntologyBranchModelingService;
import com.mgdaas.whartonto.ontology.service.OntologyService;
import com.mgdaas.whartonto.ontology.service.OntologyWorkflowService;
import com.mgdaas.whartonto.project.api.AddProjectMemberRequest;
import com.mgdaas.whartonto.project.api.CreateProjectRequest;
import com.mgdaas.whartonto.project.api.UpdateProjectRequest;
import com.mgdaas.whartonto.project.service.ProjectService;
import com.mgdaas.whartonto.runtime.api.CreateObjectSetRequest;
import com.mgdaas.whartonto.runtime.api.ObjectTraversalRequest;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.QuerySort;
import com.mgdaas.whartonto.runtime.service.AdvancedObjectQueryService;
import com.mgdaas.whartonto.runtime.service.ObjectQueryService;
import com.mgdaas.whartonto.runtime.service.ObjectSetService;
import com.mgdaas.whartonto.runtime.service.ObjectTraversalService;
import io.modelcontextprotocol.server.McpServerFeatures;
import io.modelcontextprotocol.spec.McpSchema;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * MCP 工具目录（v2 完整版，48 个工具，覆盖 7 个分组 / 6 个命名空间）：
 *
 * 分组与设计原则见 docs/mcp-server.md 与 docs/mcp-tools-v2.md：
 * - A 导航组（3）：identity.whoami、project.list、project.get（所有会话的起点）
 * - A2 项目运营组（6）：项目创建/更新、成员与角色管理、项目审计事件
 * - B 本体读取组（5）：对象类型、属性、链接类型、分支与提交查询
 * - C 建模写组（10）：强制在 OPEN 分支上生成结构化 diff commit，审批与发布留人工
 * - E 数据运行组（6）：结构化搜索、单对象下钻、聚合（含 MCP Apps 图表）、1-3 跳遍历、对象集
 * - D 数据集成组（9）：数据源、连接测试、Schema 探测、数据集/字段、映射创建与草稿编辑（激活留人工）
 * - F 动作组（9）：动作类型定义与启停、幂等执行、冲正回退、失败副作用重试、运行记录查询
 *
 * 全部复用领域 Service，权限校验随 Service 内 requirePermission 与数据级授权策略完成，无新增授权面。
 */
@Component
public class McpToolCatalog {
    private final OntologyService ontologyService;
    private final OntologyWorkflowService workflowService;
    private final OntologyBranchModelingService branchModeling;
    private final AdvancedObjectQueryService advancedQueryService;
    private final ObjectQueryService objectQueryService;
    private final ObjectAggregationService aggregationService;
    private final ObjectSetService objectSetService;
    private final ObjectTraversalService traversalService;
    private final IntegrationService integrationService;
    private final MappingDraftService mappingDraftService;
    private final ProjectService projectService;
    private final AuthService authService;
    private final ActionTypeService actionTypeService;
    private final ActionExecutionService actionExecutionService;
    private final McpToolExecutor executor;
    private final ObjectMapper objectMapper;

    public McpToolCatalog(OntologyService ontologyService,
                          OntologyWorkflowService workflowService,
                          OntologyBranchModelingService branchModeling,
                          AdvancedObjectQueryService advancedQueryService,
                          ObjectQueryService objectQueryService,
                          ObjectAggregationService aggregationService,
                          ObjectSetService objectSetService,
                          ObjectTraversalService traversalService,
                          IntegrationService integrationService,
                          MappingDraftService mappingDraftService,
                          ProjectService projectService,
                          AuthService authService,
                          ActionTypeService actionTypeService,
                          ActionExecutionService actionExecutionService,
                          ObjectMapper objectMapper,
                          McpAuditRecorder auditRecorder) {
        this.ontologyService = ontologyService;
        this.workflowService = workflowService;
        this.branchModeling = branchModeling;
        this.advancedQueryService = advancedQueryService;
        this.objectQueryService = objectQueryService;
        this.aggregationService = aggregationService;
        this.objectSetService = objectSetService;
        this.traversalService = traversalService;
        this.integrationService = integrationService;
        this.mappingDraftService = mappingDraftService;
        this.projectService = projectService;
        this.authService = authService;
        this.actionTypeService = actionTypeService;
        this.actionExecutionService = actionExecutionService;
        this.objectMapper = objectMapper;
        this.executor = new McpToolExecutor(objectMapper, auditRecorder);
    }

    public List<McpServerFeatures.SyncToolSpecification> tools() {
        List<McpServerFeatures.SyncToolSpecification> all = new ArrayList<>();
        // A 导航组
        all.add(identityWhoami());
        all.add(projectList());
        all.add(projectGet());
        // A2 项目运营组(迭代2)
        all.add(projectCreate());
        all.add(projectUpdate());
        all.add(projectAddMember());
        all.add(projectUpdateMemberRole());
        all.add(projectRemoveMember());
        all.add(projectListAuditEvents());
        // B 本体读取组
        all.add(ontologyListObjectTypes());
        all.add(ontologyGetObjectType());
        all.add(ontologyListLinkTypes());
        all.add(ontologyListBranches());
        all.add(ontologyListCommits());
        // C 建模写组(迭代2)
        all.add(ontologyCreateObjectType());
        all.add(ontologyUpdateObjectType());
        all.add(ontologyCreateProperty());
        all.add(ontologyCreateLinkType());
        all.add(ontologyUpdateProperty());
        all.add(ontologyDeleteProperty());
        all.add(ontologyUpdateLinkType());
        all.add(ontologyDeleteLinkType());
        all.add(ontologyDeleteObjectType());
        all.add(ontologyCreateBranch());
        // E 数据运行组
        all.add(runSearchObjects());
        all.add(runGetObject());
        all.add(runAggregateObjects());
        all.add(runTraverseObjects());
        all.add(runCreateObjectSet());
        all.add(runResolveObjectSet());
        // D 集成组
        all.add(intgListDatasources());
        all.add(intgTestConnection());
        all.add(intgDiscoverSchema());
        all.add(intgListDatasets());
        all.add(intgListFields());
        all.add(intgListMappings());
        all.add(intgCreateMapping());
        all.add(intgGetMappingDraft());
        all.add(intgSaveMappingDraft());
        // F 动作组
        all.add(actionListTypes());
        all.add(actionGetType());
        all.add(actionGetRun());
        all.add(actionCreateType());
        all.add(actionUpdateType());
        all.add(actionSetTypeStatus());
        all.add(actionExecute());
        all.add(actionRevertRun());
        all.add(actionRetrySideEffect());
        return all;
    }

    /* ================= A 导航组 ================= */

    private McpServerFeatures.SyncToolSpecification identityWhoami() {
        return executor.tool(
                "identity.whoami",
                "Identify the current credentials: which user this token represents (username, email), "
                        + "system role and permissions, auth strategy, and the granted "
                        + "scopes and whether they constrain the tool surface. "
                        + "Call this first to confirm who is acting, then project.list to locate projects.",
                schema(Map.of(), List.of()),
                List.of("profile"),
                (user, request) -> authService.whoami()
        );
    }

    private McpServerFeatures.SyncToolSpecification projectList() {
        return executor.tool(
                "project.list",
                "List projects the current user can access, with role and permission summary per project. "
                        + "Always call this FIRST to locate the projectId before using any project-scoped tool.",
                schema(Map.of(), List.of()),
                List.of("project:read"),
                (user, request) -> projectService.listProjects()
        );
    }

    private McpServerFeatures.SyncToolSpecification projectGet() {
        return executor.tool(
                "project.get",
                "Get project detail (code/name/status) and its member list. Requires projectId.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID (from project.list)")
                ), List.of("projectId")),
                List.of("project:read"),
                (user, request) -> Map.of(
                        "project", projectService.getProject(uuid(request, "projectId")),
                        "members", projectService.listMembers(uuid(request, "projectId"))
                )
        );
    }

    /* ================= B 本体读取组 ================= */

    private McpServerFeatures.SyncToolSpecification ontologyListObjectTypes() {
        return executor.tool(
                "ontology.list_object_types",
                "List ontology object types of a project (read-only). Set includeProperties=true to embed "
                        + "each type's properties (slower; use ontology.get_object_type for a single type instead).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "includeProperties", Map.of(
                                "type", "boolean",
                                "description", "Embed properties of each type (default false: summary only)",
                                "default", false)
                ), List.of("projectId")),
                List.of("ontology:read"),
                (user, request) -> {
                    UUID projectId = uuid(request, "projectId");
                    boolean include = boolArg(request, "includeProperties", false);
                    List<Map<String, Object>> result = new ArrayList<>();
                    for (OntologyObjectType type : ontologyService.listObjectTypes(projectId)) {
                        Map<String, Object> item = new LinkedHashMap<>();
                        item.put("id", string(type.getId()));
                        item.put("code", type.getCode());
                        item.put("name", type.getName());
                        item.put("status", type.getStatus());
                        item.put("primaryKeyProperty", type.getPrimaryKeyProperty());
                        if (include) {
                            item.put("properties", ontologyService.listProperties(projectId, type.getId()));
                        }
                        result.add(item);
                    }
                    return result;
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyGetObjectType() {
        return executor.tool(
                "ontology.get_object_type",
                "Get one object type with its FULL property definitions (code/name/dataType/required) and primary key. "
                        + "Use this before building queries, mappings, or modeling changes.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "objectTypeId", prop("string", "Object type UUID")
                ), List.of("projectId", "objectTypeId")),
                List.of("ontology:read"),
                (user, request) -> {
                    UUID projectId = uuid(request, "projectId");
                    UUID typeId = uuid(request, "objectTypeId");
                    Map<String, Object> result = new LinkedHashMap<>();
                    result.put("objectType", ontologyService.getObjectType(projectId, typeId));
                    result.put("properties", ontologyService.listProperties(projectId, typeId));
                    return result;
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyListLinkTypes() {
        return executor.tool(
                "ontology.list_link_types",
                "List link types (relationships between object types) of a project: source/target types and cardinality.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID")
                ), List.of("projectId")),
                List.of("ontology:read"),
                (user, request) -> ontologyService.listLinkTypes(uuid(request, "projectId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyListBranches() {
        return executor.tool(
                "ontology.list_branches",
                "List ontology branches with status (OPEN/MERGED/...) and base version. "
                        + "Use a branchId from here for ontology.list_commits.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID")
                ), List.of("projectId")),
                List.of("ontology:read"),
                (user, request) -> workflowService.listBranches(uuid(request, "projectId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyListCommits() {
        return executor.tool(
                "ontology.list_commits",
                "List commits on an ontology branch (each commit is a modeled change waiting in the branch). "
                        + "Get branchId from ontology.list_branches.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Branch UUID (from ontology.list_branches)")
                ), List.of("projectId", "branchId")),
                List.of("ontology:read"),
                (user, request) -> workflowService.listCommits(uuid(request, "projectId"), uuid(request, "branchId"))
        );
    }

    /* ================= E 数据运行组 ================= */

    private McpServerFeatures.SyncToolSpecification runSearchObjects() {
        return executor.tool(
                "run.search_objects",
                "Search object instances of a project (read-only). filters is a flat list of predicates combined with AND; "
                        + "for OR/NOT or nested logic pass `where` instead (kind: GROUP|PREDICATE; GROUP uses "
                        + "operator AND/OR/NOT with children, NOT takes exactly one child; PREDICATE uses property/operator/value). "
                        + "Provide either filters or where, never both. "
                        + "Property codes come from ontology.get_object_type (createdAt/updatedAt also sortable)."
                        + " Results are subject to data-level grants (object type visibility, property view masking,"
                        + " row markings, action apply).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "objectTypeId", prop("string", "Object type UUID"),
                        "text", prop("string", "Optional keyword filter"),
                        "filters", Map.of(
                                "type", "array",
                                "description", "AND-combined predicates: [{property, operator, value}]",
                                "items", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "property", Map.of("type", "string", "description", "Property code"),
                                                "operator", Map.of("type", "string",
                                                        "enum", List.of("EQ", "NE", "GT", "GTE", "LT", "LTE", "CONTAINS", "IN", "EXISTS"),
                                                        "description", "Comparison operator"),
                                                "value", Map.of("description", "Value to compare; array for IN; omit for EXISTS")),
                                        "required", List.of("property", "operator"))),
                        "where", Map.of(
                                "type", "object",
                                "description", "Nested query expression (GROUP with AND/OR/NOT children, or PREDICATE); "
                                        + "mutually exclusive with filters",
                                "properties", Map.of(
                                        "kind", Map.of("type", "string", "enum", List.of("GROUP", "PREDICATE")),
                                        "operator", Map.of("type", "string",
                                                "description", "GROUP: AND/OR/NOT; PREDICATE: EQ/NE/GT/GTE/LT/LTE/CONTAINS/IN/EXISTS"),
                                        "property", Map.of("type", "string", "description", "Property code (PREDICATE)"),
                                        "value", Map.of("description", "Comparison value (PREDICATE); array for IN; omit for EXISTS"),
                                        "children", Map.of("type", "array",
                                                "description", "Child expressions (GROUP)",
                                                "items", Map.of("type", "object"))),
                                "required", List.of("kind", "operator")),
                        "sortBy", Map.of(
                                "type", "string",
                                "description", "Optional property code to sort by"),
                        "sortDirection", Map.of(
                                "type", "string",
                                "enum", List.of("ASC", "DESC"),
                                "description", "Sort direction (default ASC)"),
                        "page", Map.of("type", "integer", "description", "0-based page (default 0)"),
                        "size", Map.of("type", "integer", "description", "Page size 1-200 (default 50)")
                ), List.of("projectId", "objectTypeId")),
                List.of("object:read"),
                (user, request) -> {
                    ObjectQueryRequest query = buildObjectQuery(request);
                    return advancedQueryService.search(uuid(request, "projectId"), query);
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification runTraverseObjects() {
        return executor.tool(
                "run.traverse_objects",
                "Traverse links from a starting object across 1-3 hops (read-only): BFS over resolved links, "
                        + "returning nodes with properties and edges (linkTypeId, direction, depth). Use for impact "
                        + "or lineage questions like 'which orders/customers are affected by this supplier'. "
                        + "objectKey comes from run.search_objects / run.get_object results.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "objectTypeId", prop("string", "Object type UUID of the starting object"),
                        "objectKey", prop("string", "Opaque object key (from search results)"),
                        "direction", Map.of("type", "string",
                                "enum", List.of("BOTH", "OUTGOING", "INCOMING"),
                                "description", "Link direction (default BOTH)"),
                        "linkTypeIds", Map.of("type", "array",
                                "description", "Optional link type UUIDs to follow (default: all)",
                                "items", Map.of("type", "string")),
                        "maxDepth", Map.of("type", "integer", "description", "1-3 hops (default 1)"),
                        "maxNodes", Map.of("type", "integer", "description", "Node cap 1-500 (default 100)")
                ), List.of("projectId", "objectTypeId", "objectKey")),
                List.of("object:read"),
                (user, request) -> traversalService.traverse(uuid(request, "projectId"), new ObjectTraversalRequest(
                        uuid(request, "objectTypeId"),
                        text(request, "objectKey"),
                        text(request, "direction"),
                        uuidList(request, "linkTypeIds"),
                        intArgOrNull(request, "maxDepth"),
                        intArgOrNull(request, "maxNodes")))
        );
    }

    private McpServerFeatures.SyncToolSpecification runGetObject() {
        return executor.tool(
                "run.get_object",
                "Get a single object instance by its objectKey (opaque key from run.search_objects results), "
                        + "including property values."
                        + " Results are subject to data-level grants (object type visibility, property view masking,"
                        + " row markings, action apply).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "objectTypeId", prop("string", "Object type UUID"),
                        "objectKey", prop("string", "Opaque object key (from search results)")
                ), List.of("projectId", "objectTypeId", "objectKey")),
                List.of("object:read"),
                (user, request) -> objectQueryService.get(
                        uuid(request, "projectId"), uuid(request, "objectTypeId"), text(request, "objectKey"))
        );
    }

    private McpServerFeatures.SyncToolSpecification runAggregateObjects() {
        return executor.tool(
                "run.aggregate_objects",
                "Aggregate object instances: metrics like COUNT/SUM/AVG/CONDITIONAL_COUNT with optional groupBy "
                        + "(PROPERTY or DATE_BUCKET), filters (AND-combined predicates) and timeWindow "
                        + "(7d/30d/90d/qtd candidate filter). SUM/AVG need numeric properties; "
                        + "CONDITIONAL_COUNT also needs operator (EQ/NE/GT/GTE/LT/LTE) and value."
                        + " Results are subject to data-level grants (object type visibility, property view masking,"
                        + " row markings, action apply).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "objectTypeId", prop("string", "Object type UUID"),
                        "metrics", Map.of(
                                "type", "array",
                                "description", "1-10 metrics",
                                "items", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "type", Map.of("type", "string",
                                                        "enum", List.of("COUNT", "SUM", "AVG", "CONDITIONAL_COUNT")),
                                                "property", Map.of("type", "string",
                                                        "description", "Property code; required unless type=COUNT"),
                                                "operator", Map.of("type", "string",
                                                        "enum", List.of("EQ", "NE", "GT", "GTE", "LT", "LTE"),
                                                        "description", "Only for CONDITIONAL_COUNT"),
                                                "value", Map.of("description", "Only for CONDITIONAL_COUNT")),
                                        "required", List.of("type"))),
                        "filters", Map.of(
                                "type", "array",
                                "description", "Optional AND-combined predicates: [{property, operator, value}] "
                                        + "(same syntax as run.search_objects)",
                                "items", Map.of(
                                        "type", "object",
                                        "properties", Map.of(
                                                "property", Map.of("type", "string", "description", "Property code"),
                                                "operator", Map.of("type", "string",
                                                        "enum", List.of("EQ", "NE", "GT", "GTE", "LT", "LTE",
                                                                "CONTAINS", "IN", "EXISTS")),
                                                "value", Map.of("description",
                                                        "Value to compare; array for IN; omit for EXISTS")),
                                        "required", List.of("property", "operator"))),
                        "timeWindow", Map.of(
                                "type", "object",
                                "description", "Optional candidate time-window filter",
                                "properties", Map.of(
                                        "property", Map.of("type", "string",
                                                "description", "updatedAt, createdAt, or a declared date property"),
                                        "interval", Map.of("type", "string", "enum", List.of("DAY", "WEEK", "MONTH")),
                                        "range", Map.of("type", "string",
                                                "enum", List.of("7d", "30d", "90d", "qtd"))),
                                "required", List.of("property", "interval", "range")),
                        "groupBy", Map.of(
                                "type", "object",
                                "description", "Optional grouping",
                                "properties", Map.of(
                                                        "type", Map.of("type", "string", "enum", List.of("PROPERTY", "DATE_BUCKET")),
                                        "property", Map.of("type", "string", "description", "Property code (createdAt/updatedAt allowed for DATE_BUCKET)"),
                                        "interval", Map.of("type", "string", "enum", List.of("DAY", "WEEK", "MONTH"),
                                                "description", "Required for DATE_BUCKET"))),
                        "maxBuckets", Map.of("type", "integer", "description", "1-200 (default 60)")
                ), List.of("projectId", "objectTypeId", "metrics")),
                null,
                List.of("object:read"),
                // MCP Apps (io.modelcontextprotocol/ui): 宿主按 _meta.ui.resourceUri 渲染
                // ui://whartonto/chart 模板,聚合结果经 structuredContent 送达;不支持
                // 该扩展的宿主忽略 _meta,工具照常返回文本。
                Map.of("ui", Map.of("resourceUri", McpChartAppResource.URI)),
                (user, request) -> {
                    List<AggregationMetric> metrics = new ArrayList<>();
                    for (Object raw : listArg(request, "metrics")) {
                        Map<?, ?> item = (Map<?, ?>) raw;
                        metrics.add(new AggregationMetric(
                                str(item.get("type")),
                                str(item.get("property")),
                                str(item.get("operator")),
                                item.get("value")));
                    }
                    AggregationGroupBy groupBy = null;
                    Map<?, ?> rawGroup = mapArg(request, "groupBy");
                    if (rawGroup != null) {
                        groupBy = new AggregationGroupBy(
                                str(rawGroup.get("type")),
                                str(rawGroup.get("property")),
                                null,
                                str(rawGroup.get("interval")));
                    }
                    ObjectQueryRequest where = buildAggregateWhere(request);
                    AggregationTimeWindow timeWindow = buildTimeWindow(request);
                    AggregationRequest aggregate = new AggregationRequest(
                            uuid(request, "objectTypeId"), where, metrics, groupBy,
                            intArg(request, "maxBuckets", 60), timeWindow);
                    return aggregationService.aggregate(uuid(request, "projectId"), aggregate);
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification runCreateObjectSet() {
        return executor.tool(
                "run.create_object_set",
                "Persist a search as a named object set (DYNAMIC re-evaluates on resolve; STATIC freezes members now). "
                        + "Object sets are the batch-target bridge: pass objectSetId to action flows. "
                        + "Reuses the same filters syntax as run.search_objects.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "name", prop("string", "Unique name (max 255 chars)"),
                        "description", prop("string", "Optional description"),
                        "mode", Map.of("type", "string", "enum", List.of("DYNAMIC", "STATIC")),
                        "visibility", Map.of("type", "string", "enum", List.of("PRIVATE", "PROJECT"),
                                "description", "Default PRIVATE"),
                        "objectTypeId", prop("string", "Object type UUID"),
                        "text", prop("string", "Optional keyword filter"),
                        "filters", Map.of(
                                "type", "array",
                                "description", "AND-combined predicates (same as run.search_objects)",
                                "items", Map.of("type", "object"))
                ), List.of("projectId", "name", "mode", "objectTypeId")),
                List.of("object:write"),
                (user, request) -> {
                    ObjectQueryRequest query = buildObjectQuery(request);
                    CreateObjectSetRequest create = new CreateObjectSetRequest(
                            text(request, "name"),
                            text(request, "description"),
                            text(request, "mode"),
                            text(request, "visibility") == null ? "PRIVATE" : text(request, "visibility"),
                            query);
                    return objectSetService.create(uuid(request, "projectId"), create);
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification runResolveObjectSet() {
        return executor.tool(
                "run.resolve_object_set",
                "Resolve an object set to a page of objects (preview batch targets before executing an action).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "objectSetId", prop("string", "Object set UUID"),
                        "page", Map.of("type", "integer", "description", "0-based (default 0)"),
                        "size", Map.of("type", "integer", "description", "1-200 (default 50)")
                ), List.of("projectId", "objectSetId")),
                List.of("object:read"),
                (user, request) -> objectSetService.resolve(
                        uuid(request, "projectId"), uuid(request, "objectSetId"),
                        intArg(request, "page", 0), Math.min(intArg(request, "size", 50), 200))
        );
    }

    /* ================= D 集成读 ================= */

    private McpServerFeatures.SyncToolSpecification intgListDatasources() {
        return executor.tool(
                "intg.list_datasources",
                "List registered data sources of a project (read-only, no credentials returned). Requires projectId.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID")
                ), List.of("projectId")),
                List.of("integration:read"),
                (user, request) -> integrationService.listDataSources(uuid(request, "projectId"))
        );
    }

    /* ================= F 动作读侧 ================= */

    private McpServerFeatures.SyncToolSpecification actionListTypes() {
        return executor.tool(
                "action.list_types",
                "List action types of a project with parameter definitions and preconditions. "
                        + "Use action.get_type for the full definition (property rules, webhooks) before executing.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID")
                ), List.of("projectId")),
                List.of("action:execute"),
                (user, request) -> actionTypeService.list(uuid(request, "projectId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification actionGetType() {
        return executor.tool(
                "action.get_type",
                "Get one action type's full definition: parameters (name/type/required/enumValues), property rules, "
                        + "preconditions, and webhook side effects. Build execute params from this.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "actionTypeId", prop("string", "Action type UUID (from action.list_types)")
                ), List.of("projectId", "actionTypeId")),
                List.of("action:execute"),
                (user, request) -> actionTypeService.get(uuid(request, "projectId"), uuid(request, "actionTypeId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification actionGetRun() {
        return executor.tool(
                "action.get_run",
                "Get an action execution record: per-object results (succeeded/failed/error) and side-effect delivery status.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "runId", prop("string", "Action run UUID")
                ), List.of("projectId", "runId")),
                List.of("action:execute"),
                (user, request) -> actionExecutionService.getRun(uuid(request, "projectId"), uuid(request, "runId"))
        );
    }

    /* ================= A2 项目运营组(迭代2) ================= */

    private McpServerFeatures.SyncToolSpecification projectCreate() {
        return executor.tool(
                "project.create",
                "Create a new project. The current user becomes its PROJECT_ADMIN. "
                        + "code must be unique.",
                schema(Map.of(
                        "code", Map.of("type", "string", "description", "Unique project code (max 64)"),
                        "name", Map.of("type", "string", "description", "Project name (max 128)"),
                        "description", Map.of("type", "string", "description", "Optional description")
                ), List.of("code", "name")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("project:write"),
                (user, request) -> projectService.createProject(new CreateProjectRequest(
                        text(request, "code"), text(request, "name"),
                        text(request, "description")))
        );
    }

    private McpServerFeatures.SyncToolSpecification projectUpdate() {
        return executor.tool(
                "project.update",
                "Update project code/name/description. Requires MEMBER_MANAGE (project admin).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "code", Map.of("type", "string", "description", "Unique code (max 64)"),
                        "name", Map.of("type", "string", "description", "Name (max 128)"),
                        "description", Map.of("type", "string", "description", "Optional description")
                ), List.of("projectId", "code", "name")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("project:write"),
                (user, request) -> projectService.updateProject(uuid(request, "projectId"),
                        new UpdateProjectRequest(text(request, "code"), text(request, "name"),
                                text(request, "description")))
        );
    }

    private McpServerFeatures.SyncToolSpecification projectAddMember() {
        return executor.tool(
                "project.add_member",
                "Add an existing user to a project with a role. Requires MEMBER_MANAGE. "
                        + "DESTRUCTIVE: grants access - confirm with the user before calling.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "username", Map.of("type", "string", "description", "Existing username"),
                        "role", Map.of("type", "string", "enum",
                                List.of("PROJECT_ADMIN", "ONTOLOGY_EDITOR", "ANALYST", "VIEWER"))
                ), List.of("projectId", "username", "role")),
                new McpSchema.ToolAnnotations(null, false, true, false, null, null),
                List.of("project:write"),
                (user, request) -> projectService.addMember(uuid(request, "projectId"),
                        new AddProjectMemberRequest(text(request, "username"), text(request, "role")))
        );
    }

    private McpServerFeatures.SyncToolSpecification projectUpdateMemberRole() {
        return executor.tool(
                "project.update_member_role",
                "Change a member's project role. Requires MEMBER_MANAGE. "
                        + "DESTRUCTIVE: changes what the member can do - confirm before calling.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "memberId", prop("string", "Member row UUID (from project.get members)"),
                        "role", Map.of("type", "string", "enum",
                                List.of("PROJECT_ADMIN", "ONTOLOGY_EDITOR", "ANALYST", "VIEWER"))
                ), List.of("projectId", "memberId", "role")),
                new McpSchema.ToolAnnotations(null, false, true, false, null, null),
                List.of("project:write"),
                (user, request) -> projectService.updateMemberRole(
                        uuid(request, "projectId"), uuid(request, "memberId"), text(request, "role"))
        );
    }

    private McpServerFeatures.SyncToolSpecification projectRemoveMember() {
        return executor.tool(
                "project.remove_member",
                "Remove a member from a project. Requires MEMBER_MANAGE. "
                        + "DESTRUCTIVE: revokes all project access - always confirm before calling.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "memberId", prop("string", "Member row UUID (from project.get members)")
                ), List.of("projectId", "memberId")),
                new McpSchema.ToolAnnotations(null, false, true, false, null, null),
                List.of("project:write"),
                (user, request) -> {
                    projectService.removeMember(uuid(request, "projectId"), uuid(request, "memberId"));
                    return Map.of("removed", true);
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification projectListAuditEvents() {
        return executor.tool(
                "project.list_audit_events",
                "List recent audit events of a project (who did what, including MCP tool calls). "
                        + "Requires AUDIT_READ.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "limit", Map.of("type", "integer", "description", "1-200 (default 100)")
                ), List.of("projectId")),
                List.of("project:read"),
                (user, request) -> projectService.listAuditEvents(
                        uuid(request, "projectId"), Math.min(intArg(request, "limit", 100), 200))
        );
    }

    /* ================= C 建模写组(迭代2) ================= */

    private McpServerFeatures.SyncToolSpecification ontologyCreateObjectType() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", prop("string", "Project UUID"));
        props.put("branchId", prop("string", "Open branch UUID (from ontology.create_branch / ontology.list_branches)"));
        props.put("code", Map.of("type", "string", "description", "Unique code (max 64, snake_case)"));
        props.put("name", Map.of("type", "string", "description", "Display name (max 128)"));
        props.put("description", Map.of("type", "string", "description", "Optional"));
        props.put("primaryKeyProperty", Map.of("type", "string",
                "description", "Property code used as primary key; it must reference a property of this object type "
                        + "with required=true (inline properties must be created with required=true)"));
        props.put("properties", Map.of(
                "type", "array",
                "description", "Recommended: inline properties created in the SAME commit (object + properties + primary key in one call)",
                "items", Map.of("type", "object",
                        "properties", Map.of(
                                "code", Map.of("type", "string", "description", "Property code (max 64)"),
                                "name", Map.of("type", "string", "description", "Display name (max 128)"),
                                "dataType", Map.of("type", "string",
                                        "enum", List.of("string", "number", "boolean", "date", "datetime", "enum", "reference", "json")),
                                "required", Map.of("type", "boolean", "description", "Default false"),
                                "enumValues", Map.of("type", "array", "items", Map.of("type", "string"),
                                        "description", "Required when dataType=enum (assembled into ruleJson); mutually exclusive with ruleJson"),
                                "ruleJson", Map.of("type", "string", "description", "Raw rule JSON; mutually exclusive with enumValues"),
                                "sourceRef", Map.of("type", "string", "description", "Optional source reference"),
                                "sortOrder", Map.of("type", "integer", "description", "Default (index+1)*10")),
                        "required", List.of("code", "name", "dataType"))));
        return executor.tool(
                "ontology.create_object_type",
                "Create an object type ON AN OPEN BRANCH as a structured diff commit, optionally with ALL its "
                        + "properties inline (recommended: object + properties + primaryKeyProperty in ONE call and "
                        + "one commit). WHONTO-101: never written to the main working model directly; the change "
                        + "stays in the branch until humans review it via merge proposal. Get branchId from "
                        + "ontology.create_branch / ontology.list_branches (branch must be OPEN). "
                        + "Requires ONTOLOGY_BRANCH_WRITE.",
                schema(props, List.of("projectId", "branchId", "code", "name")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> {
                    List<PropertyRequest> inlineProperties = parseInlineProperties(request);
                    var result = branchModeling.createObjectType(
                            uuid(request, "projectId"), uuid(request, "branchId"),
                            new ObjectTypeRequest(text(request, "code"), text(request, "name"),
                                    text(request, "description"), text(request, "primaryKeyProperty")),
                            inlineProperties);
                    Map<String, Object> payload = new LinkedHashMap<>();
                    payload.put("objectTypeId", result.entityId());
                    payload.put("commit", result.commit());
                    payload.put("propertyIds", result.propertyIds());
                    return payload;
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyUpdateObjectType() {
        return executor.tool(
                "ontology.update_object_type",
                "Update an object type ON AN OPEN BRANCH as a structured diff commit (WHONTO-101: never "
                        + "applied to the main working model directly). primaryKeyProperty must reference a "
                        + "required=true property of the object type. Get branchId from ontology.create_branch / "
                        + "ontology.list_branches (branch must be OPEN). Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Open branch UUID (from ontology.create_branch / ontology.list_branches)"),
                        "objectTypeId", prop("string", "Object type UUID"),
                        "code", Map.of("type", "string", "description", "Unique code"),
                        "name", Map.of("type", "string", "description", "Display name"),
                        "description", Map.of("type", "string", "description", "Optional"),
                        "primaryKeyProperty", Map.of("type", "string",
                                "description", "Property code; must belong to the object type and be required=true")
                ), List.of("projectId", "branchId", "objectTypeId", "code", "name")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.updateObjectType(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "objectTypeId"),
                        new ObjectTypeRequest(text(request, "code"), text(request, "name"),
                                text(request, "description"),
                                text(request, "primaryKeyProperty")))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyCreateProperty() {
        // 注:10 个参数超出 Map.of 上限(10 对),与 update_property 一致用 LinkedHashMap 保序
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", prop("string", "Project UUID"));
        props.put("branchId", prop("string", "Open branch UUID (from ontology.create_branch / ontology.list_branches)"));
        props.put("objectTypeId", prop("string", "Object type UUID"));
        props.put("code", Map.of("type", "string", "description", "Property code (max 64)"));
        props.put("name", Map.of("type", "string", "description", "Display name (max 128)"));
        props.put("dataType", Map.of("type", "string",
                "enum", List.of("string", "number", "boolean", "date", "datetime", "enum", "reference", "json")));
        props.put("required", Map.of("type", "boolean", "description", "Default false"));
        props.put("ruleJson", Map.of("type", "string", "description", "Optional rule (e.g. enum values) as JSON string"));
        props.put("enumValues", Map.of("type", "array", "items", Map.of("type", "string"),
                "description", "Shortcut for dataType=enum (assembled into ruleJson); mutually exclusive with ruleJson"));
        props.put("sourceRef", Map.of("type", "string", "description", "Optional source field reference"));
        props.put("sortOrder", Map.of("type", "integer", "description", "Display order"));
        return executor.tool(
                "ontology.create_property",
                "Add a property to an object type ON AN OPEN BRANCH as a structured diff commit (WHONTO-101: never "
                        + "written to the main working model directly). dataType is one of "
                        + "string/number/boolean/date/datetime/enum/reference/json. Get branchId from "
                        + "ontology.create_branch / ontology.list_branches (branch must be OPEN). "
                        + "Requires ONTOLOGY_BRANCH_WRITE.",
                schema(props, List.of("projectId", "branchId", "objectTypeId", "code", "name", "dataType")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.createProperty(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "objectTypeId"),
                        new PropertyRequest(text(request, "code"), text(request, "name"),
                                text(request, "dataType"), boolArg(request, "required", false),
                                ruleJsonArg(request), text(request, "sourceRef"),
                                intArgOrNull(request, "sortOrder")))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyCreateLinkType() {
        return executor.tool(
                "ontology.create_link_type",
                "Create a link type (relationship) between two object types ON AN OPEN BRANCH as a structured "
                        + "diff commit (WHONTO-101: never written to the main working model directly). cardinality "
                        + "is one of ONE_TO_ONE/ONE_TO_MANY/MANY_TO_ONE/MANY_TO_MANY. Get branchId from "
                        + "ontology.create_branch / ontology.list_branches (branch must be OPEN). "
                        + "Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Open branch UUID (from ontology.create_branch / ontology.list_branches)"),
                        "code", Map.of("type", "string", "description", "Unique code (max 64)"),
                        "name", Map.of("type", "string", "description", "Display name"),
                        "description", Map.of("type", "string", "description", "Optional"),
                        "sourceObjectTypeId", prop("string", "Source object type UUID"),
                        "targetObjectTypeId", prop("string", "Target object type UUID"),
                        "cardinality", Map.of("type", "string",
                                "enum", List.of("ONE_TO_ONE", "ONE_TO_MANY", "MANY_TO_ONE", "MANY_TO_MANY")),
                        "ruleJson", Map.of("type", "string", "description", "Optional rule JSON")
                ), List.of("projectId", "branchId", "code", "name", "sourceObjectTypeId", "targetObjectTypeId", "cardinality")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.createLinkType(
                        uuid(request, "projectId"), uuid(request, "branchId"),
                        new LinkTypeRequest(text(request, "code"), text(request, "name"),
                                text(request, "description"), uuid(request, "sourceObjectTypeId"),
                                uuid(request, "targetObjectTypeId"), text(request, "cardinality"),
                                text(request, "ruleJson")))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyUpdateProperty() {
        // 注:11 个参数超出 Map.of 上限(10),与 create_object_type 一致用 LinkedHashMap 保序
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", prop("string", "Project UUID"));
        props.put("branchId", prop("string", "Open branch UUID"));
        props.put("propertyId", prop("string", "Property UUID (from ontology.get_object_type)"));
        props.put("code", Map.of("type", "string", "description", "New code (optional)"));
        props.put("name", Map.of("type", "string", "description", "New display name (optional)"));
        props.put("dataType", Map.of("type", "string",
                "enum", List.of("string", "number", "boolean", "date", "datetime", "enum", "reference", "json"),
                "description", "Optional"));
        props.put("required", Map.of("type", "boolean", "description", "Optional"));
        props.put("enumValues", Map.of("type", "array", "items", Map.of("type", "string"),
                "description", "Optional; assembled into ruleJson; mutually exclusive with ruleJson"));
        props.put("ruleJson", Map.of("type", "string", "description", "Optional raw rule JSON"));
        props.put("sourceRef", Map.of("type", "string", "description", "Optional"));
        props.put("sortOrder", Map.of("type", "integer", "description", "Optional"));
        return executor.tool(
                "ontology.update_property",
                "Update a property ON AN OPEN BRANCH as a structured diff commit. Partial update: pass only the "
                        + "fields to change (omitted fields keep their values at publish time). enumValues is a "
                        + "shortcut that assembles ruleJson for dataType=enum. Requires ONTOLOGY_BRANCH_WRITE.",
                schema(props, List.of("projectId", "branchId", "propertyId")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.updateProperty(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "propertyId"),
                        new PropertyUpdateRequest(text(request, "code"), text(request, "name"),
                                text(request, "dataType"), boolArgOrNull(request, "required"),
                                ruleJsonArg(request), text(request, "sourceRef"),
                                intArgOrNull(request, "sortOrder")))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyDeleteProperty() {
        return executor.tool(
                "ontology.delete_property",
                "Delete a property ON AN OPEN BRANCH as a structured diff commit (the main working model row is "
                        + "removed only at publish time; recreating the same code on this branch is allowed). "
                        + "DESTRUCTIVE: confirm with the user before calling. "
                        + "Warning: deleting an entity that was updated earlier in the SAME branch can make the "
                        + "branch unpublishable (publish applies deletes before updates); avoid update-then-delete "
                        + "sequences in one branch. Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Open branch UUID"),
                        "propertyId", prop("string", "Property UUID (from ontology.get_object_type)")
                ), List.of("projectId", "branchId", "propertyId")),
                new McpSchema.ToolAnnotations(null, false, true, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.deleteProperty(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "propertyId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyUpdateLinkType() {
        return executor.tool(
                "ontology.update_link_type",
                "Update a link type ON AN OPEN BRANCH as a structured diff commit. Partial update: pass only the "
                        + "fields to change. Get linkTypeId from ontology.list_link_types. "
                        + "Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Open branch UUID"),
                        "linkTypeId", prop("string", "Link type UUID (from ontology.list_link_types)"),
                        "code", Map.of("type", "string", "description", "New code (optional)"),
                        "name", Map.of("type", "string", "description", "New display name (optional)"),
                        "description", Map.of("type", "string", "description", "Optional"),
                        "sourceObjectTypeId", prop("string", "New source object type UUID (optional)"),
                        "targetObjectTypeId", prop("string", "New target object type UUID (optional)"),
                        "cardinality", Map.of("type", "string",
                                "enum", List.of("ONE_TO_ONE", "ONE_TO_MANY", "MANY_TO_ONE", "MANY_TO_MANY"),
                                "description", "Optional"),
                        "ruleJson", Map.of("type", "string", "description", "Optional rule JSON")
                ), List.of("projectId", "branchId", "linkTypeId")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.updateLinkType(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "linkTypeId"),
                        new LinkTypeUpdateRequest(text(request, "code"), text(request, "name"),
                                text(request, "description"), uuidOrNull(arg(request, "sourceObjectTypeId")),
                                uuidOrNull(arg(request, "targetObjectTypeId")), text(request, "cardinality"),
                                text(request, "ruleJson")))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyDeleteLinkType() {
        return executor.tool(
                "ontology.delete_link_type",
                "Delete a link type ON AN OPEN BRANCH as a structured diff commit (main working model row removed "
                        + "only at publish time). DESTRUCTIVE: confirm with the user before calling. "
                        + "Warning: deleting an entity that was updated earlier in the SAME branch can make the "
                        + "branch unpublishable (publish applies deletes before updates); avoid update-then-delete "
                        + "sequences in one branch. Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Open branch UUID"),
                        "linkTypeId", prop("string", "Link type UUID (from ontology.list_link_types)")
                ), List.of("projectId", "branchId", "linkTypeId")),
                new McpSchema.ToolAnnotations(null, false, true, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.deleteLinkType(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "linkTypeId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyDeleteObjectType() {
        return executor.tool(
                "ontology.delete_object_type",
                "Delete an object type ON AN OPEN BRANCH as a structured diff commit (main working model row "
                        + "removed only at publish time). Rejected with ONTOLOGY_OBJECT_TYPE_IN_USE while the type "
                        + "still has properties or link types in the branch-visible state - delete/link cleanup "
                        + "first. DESTRUCTIVE: confirm with the user before calling. Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "branchId", prop("string", "Open branch UUID"),
                        "objectTypeId", prop("string", "Object type UUID")
                ), List.of("projectId", "branchId", "objectTypeId")),
                new McpSchema.ToolAnnotations(null, false, true, false, null, null),
                List.of("ontology:write"),
                (user, request) -> branchModeling.deleteObjectType(
                        uuid(request, "projectId"), uuid(request, "branchId"), uuid(request, "objectTypeId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification ontologyCreateBranch() {
        return executor.tool(
                "ontology.create_branch",
                "Create an OPEN branch based on the latest published version, for isolated modeling work. "
                        + "MCP modeling tools (ontology.* modeling tools: create/update/delete_object_type, "
                        + "create_property, create_link_type and their update/delete counterparts) "
                        + "require a branch like this - modeling changes land on the branch as commits and reach main "
                        + "only after human review via merge proposal. Requires ONTOLOGY_BRANCH_WRITE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "name", Map.of("type", "string", "description", "Branch name (unique among open branches)"),
                        "description", Map.of("type", "string", "description", "Optional")
                ), List.of("projectId", "name")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("ontology:write"),
                (user, request) -> workflowService.createBranch(uuid(request, "projectId"),
                        new CreateBranchRequest(text(request, "name"), text(request, "description")))
        );
    }

    /* ================= D 集成组扩展(迭代2) ================= */

    private McpServerFeatures.SyncToolSpecification intgTestConnection() {
        return executor.tool(
                "intg.test_connection",
                "Test a data source connection config WITHOUT saving it (trial-and-error friendly). "
                        + "type is one of postgres/mysql/oracle/sqlserver; configJson is the connection JSON. "
                        + "Requires INTEGRATION_MANAGE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "type", Map.of("type", "string",
                                "enum", List.of("postgres", "mysql", "oracle", "sqlserver")),
                        "configJson", Map.of("type", "string",
                                "description", "Connection config JSON, e.g. {\"host\":..,\"port\":..,\"database\":..,\"username\":..,\"password\":..}")
                ), List.of("projectId", "type", "configJson")),
                List.of("integration:write"),
                (user, request) -> integrationService.testConnection(uuid(request, "projectId"),
                        new TestDataSourceConnectionRequest(text(request, "type"), text(request, "configJson")))
        );
    }

    private McpServerFeatures.SyncToolSpecification intgDiscoverSchema() {
        return executor.tool(
                "intg.discover_schema",
                "Discover tables/columns of a REGISTERED data source (use intg.list_datasources for sourceId). "
                        + "Requires INTEGRATION_MANAGE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "sourceId", prop("string", "Data source UUID")
                ), List.of("projectId", "sourceId")),
                List.of("integration:write"),
                (user, request) -> integrationService.discoverSchema(
                        uuid(request, "projectId"), uuid(request, "sourceId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification intgListDatasets() {
        return executor.tool(
                "intg.list_datasets",
                "List datasets of a project. Requires INTEGRATION_READ.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID")
                ), List.of("projectId")),
                List.of("integration:read"),
                (user, request) -> integrationService.listDatasets(uuid(request, "projectId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification intgListFields() {
        return executor.tool(
                "intg.list_fields",
                "List data fields (columns) of a dataset, including field UUIDs needed as sourceFieldId "
                        + "by intg.create_mapping and intg.save_mapping_draft. Use intg.list_datasets for datasetId. "
                        + "Optional schemaSnapshotId returns fields of that snapshot (e.g. a mapping's own snapshot) "
                        + "instead of the dataset's current one. Requires INTEGRATION_READ.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "datasetId", prop("string", "Dataset UUID (from intg.list_datasets)"),
                        "schemaSnapshotId", prop("string", "Optional snapshot UUID; defaults to the dataset's current snapshot")
                ), List.of("projectId", "datasetId")),
                List.of("integration:read"),
                (user, request) -> integrationService.listFields(
                        uuid(request, "projectId"),
                        uuid(request, "datasetId"),
                        uuidOrNull(arg(request, "schemaSnapshotId")))
        );
    }

    private McpServerFeatures.SyncToolSpecification intgCreateMapping() {
        Map<String, Object> fieldItem = new LinkedHashMap<>();
        fieldItem.put("type", "object");
        Map<String, Object> fieldProps = new LinkedHashMap<>();
        fieldProps.put("sourceFieldId", prop("string", "Data field UUID (from intg.list_fields)"));
        fieldProps.put("targetPropertyId", prop("string", "Ontology property UUID (from ontology.get_object_type)"));
        fieldProps.put("fieldRole", Map.of("type", "string",
                "description", "PRIMARY_KEY / PROPERTY / REFERENCE_KEY / EVENT_TIMESTAMP",
                "enum", List.of("PRIMARY_KEY", "PROPERTY", "REFERENCE_KEY", "EVENT_TIMESTAMP")));
        fieldProps.put("transformExpression", Map.of("type", "string", "description", "Optional"));
        fieldItem.put("properties", fieldProps);
        Map<String, Object> linkItem = new LinkedHashMap<>();
        linkItem.put("type", "object");
        Map<String, Object> linkProps = new LinkedHashMap<>();
        linkProps.put("linkTypeId", prop("string", "Link type UUID"));
        linkProps.put("sourceFieldId", prop("string", "Data field UUID holding the referenced identity key"));
        linkProps.put("direction", Map.of("type", "string",
                "description", "OUTGOING / INCOMING", "enum", List.of("OUTGOING", "INCOMING")));
        linkProps.put("orphanPolicy", Map.of("type", "string", "description", "Optional, only DEFER supported"));
        linkItem.put("properties", linkProps);
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", prop("string", "Project UUID"));
        props.put("name", Map.of("type", "string", "description", "Mapping name"));
        props.put("datasetId", prop("string", "Dataset UUID (from intg.list_datasets)"));
        props.put("schemaSnapshotId", prop("string", "Schema snapshot UUID (from intg.list_datasets)"));
        props.put("objectTypeId", prop("string", "Object type UUID (from ontology.list_object_types)"));
        props.put("fields", Map.of("type", "array", "items", fieldItem));
        props.put("linkMappings", Map.of("type", "array", "items", linkItem));
        props.put("operationFieldId", Map.of("type", "string", "description", "Optional"));
        props.put("missingRowPolicy", Map.of("type", "string", "description", "Optional, RETAIN/DELETE_CONTRIBUTION"));
        props.put("sourcePriority", Map.of("type", "integer", "description", "Optional"));
        props.put("conflictPolicy", Map.of("type", "string", "description", "Optional, PRIORITY/REJECT"));
        return executor.tool(
                "intg.create_mapping",
                "Create a NEW ontology mapping in DRAFT status binding one object type to one dataset "
                        + "(fields: property-to-column bindings; linkMappings: relationship bindings). "
                        + "Field roles are PRIMARY_KEY/PROPERTY/REFERENCE_KEY/EVENT_TIMESTAMP; link directions are "
                        + "OUTGOING/INCOMING. This unblocks intg.get_mapping_draft/intg.save_mapping_draft on projects "
                        + "with no mapping yet. Activation (making it effective) stays a MANUAL console step - "
                        + "activation triggers data hydration. Requires MAPPING_EDIT.",
                schema(props, List.of("projectId", "name", "datasetId", "schemaSnapshotId", "objectTypeId", "fields")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("integration:write"),
                (user, request) -> {
                    List<MappingFieldRequest> fields = new ArrayList<>();
                    for (Object raw : listArgOrThrow(request, "fields")) {
                        Map<?, ?> m = (Map<?, ?>) raw;
                        fields.add(new MappingFieldRequest(
                                uuidOrNull(m.get("sourceFieldId")),
                                UUID.fromString(str(m.get("targetPropertyId"))),
                                str(m.get("fieldRole")),
                                str(m.get("transformExpression"))));
                    }
                    List<LinkMappingRequest> links = new ArrayList<>();
                    List<?> rawLinks = listArg(request, "linkMappings");
                    if (rawLinks != null) {
                        for (Object raw : rawLinks) {
                            Map<?, ?> m = (Map<?, ?>) raw;
                            links.add(new LinkMappingRequest(
                                    UUID.fromString(str(m.get("linkTypeId"))),
                                    UUID.fromString(str(m.get("sourceFieldId"))),
                                    str(m.get("direction")),
                                    str(m.get("orphanPolicy"))));
                        }
                    }
                    CreateMappingRequest create = new CreateMappingRequest(
                            text(request, "name"),
                            uuid(request, "datasetId"),
                            uuid(request, "objectTypeId"),
                            uuid(request, "schemaSnapshotId"),
                            fields, links,
                            uuidOrNull(arg(request, "operationFieldId")),
                            text(request, "missingRowPolicy"),
                            intArgOrNull(request, "sourcePriority"),
                            text(request, "conflictPolicy"));
                    return integrationService.createMapping(uuid(request, "projectId"), create);
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification intgListMappings() {
        return executor.tool(
                "intg.list_mappings",
                "List ontology mappings (dataset-to-object-type mappings) of a project. Requires INTEGRATION_READ.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID")
                ), List.of("projectId")),
                List.of("integration:read"),
                (user, request) -> integrationService.listMappings(uuid(request, "projectId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification intgGetMappingDraft() {
        return executor.tool(
                "intg.get_mapping_draft",
                "Read the current mapping draft (fields, link mappings, baseMappingUpdatedAt for optimistic save). "
                        + "Requires MAPPING_EDIT.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "mappingId", prop("string", "Mapping UUID (from intg.list_mappings)")
                ), List.of("projectId", "mappingId")),
                List.of("integration:read"),
                (user, request) -> mappingDraftService.get(uuid(request, "projectId"), uuid(request, "mappingId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification intgSaveMappingDraft() {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", prop("string", "Project UUID"));
        props.put("mappingId", prop("string", "Mapping UUID"));
        props.put("name", Map.of("type", "string", "description", "Draft name"));
        props.put("schemaSnapshotId", prop("string", "Schema snapshot UUID (from draft)"));
        props.put("fields", Map.of(
                "type", "array",
                "description", "Field mappings: [{sourceFieldId, targetPropertyId, "
                        + "fieldRole(PRIMARY_KEY/PROPERTY/REFERENCE_KEY/EVENT_TIMESTAMP), transformExpression}]",
                "items", Map.of("type", "object")));
        props.put("linkMappings", Map.of(
                "type", "array",
                "description", "[{linkTypeId, sourceFieldId, direction(OUTGOING/INCOMING), orphanPolicy}]",
                "items", Map.of("type", "object")));
        props.put("operationFieldId", Map.of("type", "string", "description", "Optional"));
        props.put("missingRowPolicy", Map.of("type", "string", "description", "Optional"));
        props.put("sourcePriority", Map.of("type", "integer", "description", "Optional"));
        props.put("conflictPolicy", Map.of("type", "string", "description", "Optional"));
        props.put("baseMappingUpdatedAt", Map.of("type", "string",
                "description", "Optimistic-lock timestamp from intg.get_mapping_draft (ISO-8601, unchanged pass-back)"));
        return executor.tool(
                "intg.save_mapping_draft",
                "Save changes to a mapping DRAFT only (activation stays a manual console step - "
                        + "activation triggers data hydration). Read the draft first with intg.get_mapping_draft "
                        + "and pass back its baseMappingUpdatedAt unchanged. Requires MAPPING_EDIT.",
                schema(props, List.of("projectId", "mappingId", "name", "schemaSnapshotId", "fields", "linkMappings",
                        "baseMappingUpdatedAt")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("integration:write"),
                (user, request) -> {
                    List<MappingFieldRequest> fields = new ArrayList<>();
                    List<?> rawFields = listArg(request, "fields");
                    if (rawFields != null) {
                        for (Object raw : rawFields) {
                            Map<?, ?> m = (Map<?, ?>) raw;
                            fields.add(new MappingFieldRequest(
                                    uuidOrNull(m.get("sourceFieldId")),
                                    UUID.fromString(str(m.get("targetPropertyId"))),
                                    str(m.get("fieldRole")),
                                    str(m.get("transformExpression"))));
                        }
                    }
                    List<LinkMappingRequest> links = new ArrayList<>();
                    List<?> rawLinks = listArg(request, "linkMappings");
                    if (rawLinks != null) {
                        for (Object raw : rawLinks) {
                            Map<?, ?> m = (Map<?, ?>) raw;
                            links.add(new LinkMappingRequest(
                                    UUID.fromString(str(m.get("linkTypeId"))),
                                    UUID.fromString(str(m.get("sourceFieldId"))),
                                    str(m.get("direction")),
                                    str(m.get("orphanPolicy"))));
                        }
                    }
                    UpdateMappingDraftRequest update = new UpdateMappingDraftRequest(
                            text(request, "name"),
                            uuid(request, "schemaSnapshotId"),
                            fields, links,
                            uuidOrNull(arg(request, "operationFieldId")),
                            text(request, "missingRowPolicy"),
                            intArgOrNull(request, "sourcePriority"),
                            text(request, "conflictPolicy"),
                            java.time.LocalDateTime.parse(text(request, "baseMappingUpdatedAt")));
                    return mappingDraftService.save(uuid(request, "projectId"), uuid(request, "mappingId"), update);
                }
        );
    }

    /* ================= F 动作执行组(迭代2) ================= */

    private McpServerFeatures.SyncToolSpecification actionCreateType() {
        return executor.tool(
                "action.create_type",
                "Define a new action type on a target object type. parameters: [{name,label,type"
                        + "(string/number/boolean/enum),required,enumValues}]. propertyRules: "
                        + "[{propertyCode,valueSource(PARAM/STATIC/CURRENT_USER/SUBMIT_TIME),paramName,staticValue}] "
                        + "describing which object properties the action edits (CURRENT_USER writes the executing "
                        + "user UUID, SUBMIT_TIME writes the execution timestamp; both need no further config, "
                        + "staticValue is a plain string). preconditions: "
                        + "[{propertyCode,operator(EQ/NE/NOT_NULL),value}] guarding execution (NOT_NULL omits value). "
                        + "webhooks: [{method,url(https),event,payloadTemplate}] side effects. "
                        + "Read action.get_type outputs of existing types for concrete examples. Requires ACTION_DEFINE.",
                actionDefinitionSchema(false),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("action:execute"),
                (user, request) -> actionTypeService.create(uuid(request, "projectId"),
                        buildSaveActionTypeRequest(request))
        );
    }

    private McpServerFeatures.SyncToolSpecification actionUpdateType() {
        return executor.tool(
                "action.update_type",
                "Update an existing action type definition (parameters/propertyRules/preconditions/webhooks). "
                        + "Version-checked: concurrent modification returns ACTION_TYPE_VERSION_CONFLICT. "
                        + "Read current definition with action.get_type first. Requires ACTION_DEFINE.",
                actionDefinitionSchema(true),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("action:execute"),
                (user, request) -> actionTypeService.update(
                        uuid(request, "projectId"), uuid(request, "actionTypeId"),
                        buildSaveActionTypeRequest(request))
        );
    }

    private McpServerFeatures.SyncToolSpecification actionSetTypeStatus() {
        return executor.tool(
                "action.set_type_status",
                "Enable or disable an action type. Disabled types reject execution. Requires ACTION_DEFINE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "actionTypeId", prop("string", "Action type UUID"),
                        "status", Map.of("type", "string", "enum", List.of("ENABLED", "DISABLED"))
                ), List.of("projectId", "actionTypeId", "status")),
                new McpSchema.ToolAnnotations(null, false, false, true, null, null),
                List.of("action:execute"),
                (user, request) -> actionTypeService.setStatus(
                        uuid(request, "projectId"), uuid(request, "actionTypeId"), text(request, "status"))
        );
    }

    /** create/update 共用的动作类型定义 schema(update 额外要求 actionTypeId)。 */
    private Map<String, Object> actionDefinitionSchema(boolean isUpdate) {
        Map<String, Object> props = new LinkedHashMap<>();
        props.put("projectId", prop("string", "Project UUID"));
        if (isUpdate) {
            props.put("actionTypeId", prop("string", "Action type UUID (from action.list_types)"));
        }
        props.put("code", Map.of("type", "string", "description", "Unique action code (create only; max 64)"));
        props.put("name", Map.of("type", "string", "description", "Display name"));
        props.put("description", Map.of("type", "string", "description", "Optional"));
        props.put("targetObjectTypeId", prop("string", "Target object type UUID (from ontology.list_object_types)"));
        props.put("status", Map.of("type", "string", "enum", List.of("ENABLED", "DISABLED"),
                "description", "Default ENABLED"));
        props.put("parameters", Map.of(
                "type", "array",
                "description", "Input parameters the executor must supply",
                "items", Map.of("type", "object",
                        "properties", Map.of(
                                "name", Map.of("type", "string", "description", "Identifier (param name)"),
                                "label", Map.of("type", "string", "description", "Display label"),
                                "type", Map.of("type", "string",
                                        "enum", List.of("string", "number", "boolean", "enum")),
                                "required", Map.of("type", "boolean"),
                                "enumValues", Map.of("type", "array", "items", Map.of("type", "string"),
                                        "description", "Required when type=enum")))));
        props.put("propertyRules", Map.of(
                "type", "array",
                "description", "Object property edits applied by this action",
                "items", Map.of("type", "object",
                        "properties", Map.of(
                                "propertyCode", Map.of("type", "string", "description", "Target property on the object"),
                                "valueSource", Map.of("type", "string",
                                        "enum", List.of("PARAM", "STATIC", "CURRENT_USER", "SUBMIT_TIME")),
                                "paramName", Map.of("type", "string", "description", "For valueSource=PARAM"),
                                "staticValue", Map.of("type", "string",
                                        "description", "Plain string for STATIC (written as-is)")))));
        props.put("preconditions", Map.of(
                "type", "array",
                "description", "Optional guards checked before edits",
                "items", Map.of("type", "object",
                        "properties", Map.of(
                                "propertyCode", Map.of("type", "string"),
                                "operator", Map.of("type", "string",
                                        "enum", List.of("EQ", "NE", "NOT_NULL")),
                                "value", Map.of("description", "Comparison value")))));
        props.put("webhooks", Map.of(
                "type", "array",
                "description", "Optional webhook side effects fired after edits",
                "items", Map.of("type", "object",
                        "properties", Map.of(
                                "method", Map.of("type", "string", "enum", List.of("POST", "PUT", "PATCH")),
                                "url", Map.of("type", "string", "description", "Must be https"),
                                "event", Map.of("type", "string", "description", "Event name"),
                                "headersJson", Map.of("type", "string", "description", "Optional JSON object string"),
                                "payloadTemplate", Map.of("type", "string", "description", "Optional")))));
        List<String> required = new ArrayList<>(List.of("projectId", "code", "name", "targetObjectTypeId"));
        if (isUpdate) {
            required.add("actionTypeId");
        }
        return schema(props, required);
    }

    private ActionDtos.SaveActionTypeRequest buildSaveActionTypeRequest(McpSchema.CallToolRequest request) {
        List<ActionDtos.ParameterDefinition> parameters = new ArrayList<>();
        List<?> rawParams = listArg(request, "parameters");
        if (rawParams != null) {
            for (Object raw : rawParams) {
                Map<?, ?> m = (Map<?, ?>) raw;
                List<String> enumValues = null;
                List<?> rawEnums = m.get("enumValues") instanceof List<?> list ? list : null;
                if (rawEnums != null) {
                    enumValues = new ArrayList<>();
                    for (Object e : rawEnums) {
                        enumValues.add(String.valueOf(e));
                    }
                }
                parameters.add(new ActionDtos.ParameterDefinition(
                        str(m.get("name")), str(m.get("label")), str(m.get("type")),
                        Boolean.TRUE.equals(m.get("required")), enumValues));
            }
        }
        List<ActionDtos.PropertyRule> rules = new ArrayList<>();
        List<?> rawRules = listArg(request, "propertyRules");
        if (rawRules != null) {
            for (Object raw : rawRules) {
                Map<?, ?> m = (Map<?, ?>) raw;
                rules.add(new ActionDtos.PropertyRule(
                        null, str(m.get("propertyCode")), str(m.get("valueSource")),
                        str(m.get("paramName")), str(m.get("staticValue"))));
            }
        }
        List<ActionDtos.Precondition> preconditions = new ArrayList<>();
        List<?> rawPre = listArg(request, "preconditions");
        if (rawPre != null) {
            for (Object raw : rawPre) {
                Map<?, ?> m = (Map<?, ?>) raw;
                preconditions.add(new ActionDtos.Precondition(
                        null, str(m.get("propertyCode")), str(m.get("operator")), jsonScalar(m.get("value"))));
            }
        }
        List<ActionDtos.WebhookSideEffect> webhooks = new ArrayList<>();
        List<?> rawHooks = listArg(request, "webhooks");
        if (rawHooks != null) {
            for (Object raw : rawHooks) {
                Map<?, ?> m = (Map<?, ?>) raw;
                webhooks.add(new ActionDtos.WebhookSideEffect(
                        str(m.get("method")), str(m.get("url")), str(m.get("event")),
                        str(m.get("headersJson")), str(m.get("hmacSecret")), str(m.get("payloadTemplate"))));
            }
        }
        return new ActionDtos.SaveActionTypeRequest(
                text(request, "code"), text(request, "name"), text(request, "description"),
                uuid(request, "targetObjectTypeId"), text(request, "status"),
                parameters, rules, preconditions, webhooks);
    }

    private McpServerFeatures.SyncToolSpecification actionExecute() {
        return executor.tool(
                "action.execute",
                "Execute an action type on target objects. Get parameter definitions from action.get_type and "
                        + "build params accordingly. Targets: objectIds (explicit list) OR objectSetId "
                        + "(batch from run.create_object_set - resolve it first to preview). "
                        + "requestId makes it idempotent: same requestId returns the existing run. "
                        + "DESTRUCTIVE: modifies object properties and may fire webhooks - "
                        + "always confirm scope with the user before calling. Requires ACTION_EXECUTE."
                        + " Results are subject to data-level grants (object type visibility, property view masking,"
                        + " row markings, action apply).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "actionTypeId", prop("string", "Action type UUID (from action.list_types)"),
                        "requestId", Map.of("type", "string",
                                "description", "Idempotency key: reuse to get the same run back"),
                        "params", Map.of("type", "object",
                                "description", "Action params per action.get_type definitions"),
                        "objectIds", Map.of("type", "array", "items", Map.of("type", "string"),
                                "description", "Explicit target object UUIDs"),
                        "objectSetId", Map.of("type", "string",
                                "description", "Object set UUID (from run.create_object_set) as batch target")
                ), List.of("projectId", "actionTypeId", "requestId")),
                new McpSchema.ToolAnnotations(null, false, true, true, null, null),
                List.of("action:execute"),
                (user, request) -> {
                    List<UUID> objectIds = null;
                    List<?> rawIds = listArg(request, "objectIds");
                    if (rawIds != null) {
                        objectIds = new ArrayList<>();
                        for (Object raw : rawIds) {
                            objectIds.add(UUID.fromString(raw.toString()));
                        }
                    }
                    Map<?, ?> params = mapArg(request, "params");
                    @SuppressWarnings("unchecked")
                    Map<String, Object> paramsMap = params == null ? Map.of() : (Map<String, Object>) params;
                    ActionDtos.ExecuteActionRequest execute = new ActionDtos.ExecuteActionRequest(
                            text(request, "requestId"), paramsMap, objectIds, uuidOrNull(arg(request, "objectSetId")));
                    return actionExecutionService.execute(
                            uuid(request, "projectId"), uuid(request, "actionTypeId"), execute);
                }
        );
    }

    private McpServerFeatures.SyncToolSpecification actionRevertRun() {
        return executor.tool(
                "action.revert_run",
                "Revert a completed action run (restores object properties from the run's edits). "
                        + "DESTRUCTIVE: confirm with the user before calling. Requires ACTION_EXECUTE."
                        + " Results are subject to data-level grants (object type visibility, property view masking,"
                        + " row markings, action apply).",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "runId", prop("string", "Action run UUID")
                ), List.of("projectId", "runId")),
                new McpSchema.ToolAnnotations(null, false, true, true, null, null),
                List.of("action:execute"),
                (user, request) -> actionExecutionService.revert(uuid(request, "projectId"), uuid(request, "runId"))
        );
    }

    private McpServerFeatures.SyncToolSpecification actionRetrySideEffect() {
        return executor.tool(
                "action.retry_side_effect",
                "Retry a failed webhook side-effect delivery of an action run. Requires ACTION_EXECUTE.",
                schema(Map.of(
                        "projectId", prop("string", "Project UUID"),
                        "runId", prop("string", "Action run UUID"),
                        "effectId", prop("string", "Side effect UUID (from action.get_run)")
                ), List.of("projectId", "runId", "effectId")),
                new McpSchema.ToolAnnotations(null, false, false, false, null, null),
                List.of("action:execute"),
                (user, request) -> actionExecutionService.retrySideEffect(
                        uuid(request, "projectId"), uuid(request, "runId"), uuid(request, "effectId"))
        );
    }

    /* ================= helpers ================= */

    /** 把结构化 filters + sortBy 构造为内部 ObjectQueryRequest(AND 组合的谓词列表);传了 where 时用嵌套表达式。 */
    private ObjectQueryRequest buildObjectQuery(McpSchema.CallToolRequest request) {
        UUID objectTypeId = uuid(request, "objectTypeId");
        rejectFiltersAndWhereTogether(request);
        QueryExpression where = whereFromFilters(request);
        if (where == null) {
            where = buildWhereExpression(arg(request, "where"));
        }
        List<QuerySort> sorts = List.of();
        String sortBy = text(request, "sortBy");
        if (sortBy != null && !sortBy.isBlank()) {
            String direction = text(request, "sortDirection") == null ? "ASC" : text(request, "sortDirection");
            sorts = List.of(new QuerySort(sortBy, direction));
        }
        return new ObjectQueryRequest(
                objectTypeId,
                text(request, "text"),
                where,
                sorts,
                intArg(request, "page", 0),
                Math.min(intArg(request, "size", 50), 200));
    }

    /** filters(AND 平铺)与 where(嵌套)互斥:同时出现即拒绝,避免静默忽略其中一个。 */
    private void rejectFiltersAndWhereTogether(McpSchema.CallToolRequest request) {
        if (listArg(request, "filters") != null && arg(request, "where") != null) {
            throw new AppException("MCP_ARGUMENT_INVALID", "Provide either filters or where, not both");
        }
    }

    private QueryExpression whereFromFilters(McpSchema.CallToolRequest request) {
        List<?> filters = listArg(request, "filters");
        if (filters == null || filters.isEmpty()) {
            return null;
        }
        List<QueryExpression> predicates = new ArrayList<>();
        for (Object raw : filters) {
            Map<?, ?> f = (Map<?, ?>) raw;
            predicates.add(new QueryExpression(
                    "PREDICATE",
                    str(f.get("operator")),
                    str(f.get("property")),
                    objectMapper.valueToTree(f.get("value")),
                    null));
        }
        return new QueryExpression("GROUP", "AND", null, null, predicates);
    }

    /** 聚合的 filters 复用 search 的谓词语法,构造为 where 底座(聚合不支持 text/sort,忽略其余字段)。 */
    private ObjectQueryRequest buildAggregateWhere(McpSchema.CallToolRequest request) {
        QueryExpression where = whereFromFilters(request);
        if (where == null) {
            return null;
        }
        return new ObjectQueryRequest(uuid(request, "objectTypeId"), null, where, List.of(), 0, 1);
    }

    private QueryExpression buildWhereExpression(Object raw) {
        if (raw == null) {
            return null;
        }
        Map<?, ?> node = (Map<?, ?>) raw;
        String kind = str(node.get("kind"));
        String operator = str(node.get("operator"));
        if ("GROUP".equals(kind)) {
            List<?> rawChildren = node.get("children") instanceof List<?> list ? list : List.of();
            List<QueryExpression> children = new ArrayList<>();
            for (Object child : rawChildren) {
                children.add(buildWhereExpression(child));
            }
            return new QueryExpression("GROUP", operator, null, null, children);
        }
        return new QueryExpression(
                "PREDICATE",
                operator,
                str(node.get("property")),
                objectMapper.valueToTree(node.get("value")),
                null);
    }

    private AggregationTimeWindow buildTimeWindow(McpSchema.CallToolRequest request) {
        Map<?, ?> raw = mapArg(request, "timeWindow");
        if (raw == null) {
            return null;
        }
        return new AggregationTimeWindow(
                str(raw.get("property")),
                str(raw.get("interval")),
                str(raw.get("range")));
    }

    private static List<UUID> uuidList(McpSchema.CallToolRequest request, String key) {
        List<?> values = listArg(request, key);
        if (values == null || values.isEmpty()) {
            return List.of();
        }
        List<UUID> ids = new ArrayList<>();
        for (Object value : values) {
            ids.add(uuidOrNull(value));
        }
        return ids;
    }

    private static Map<String, Object> schema(Map<String, Object> properties, List<String> required) {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", properties);
        if (!required.isEmpty()) {
            schema.put("required", required);
        }
        return schema;
    }

    private static Map<String, Object> prop(String type, String description) {
        Map<String, Object> p = new LinkedHashMap<>();
        p.put("type", type);
        p.put("description", description);
        return p;
    }

    private static Object arg(McpSchema.CallToolRequest request, String key) {
        return request.arguments() == null ? null : request.arguments().get(key);
    }

    private static String text(McpSchema.CallToolRequest request, String key) {
        Object value = arg(request, key);
        return value == null ? null : value.toString();
    }

    private static String str(Object value) {
        return value == null ? null : value.toString();
    }

    private static int intArg(McpSchema.CallToolRequest request, String key, int defaultValue) {
        Object value = arg(request, key);
        if (value instanceof Number number) {
            return number.intValue();
        }
        return defaultValue;
    }

    private static boolean boolArg(McpSchema.CallToolRequest request, String key, boolean defaultValue) {
        Object value = arg(request, key);
        if (value instanceof Boolean b) {
            return b;
        }
        return defaultValue;
    }

    private static List<?> listArg(McpSchema.CallToolRequest request, String key) {
        Object value = arg(request, key);
        return value instanceof List<?> list ? list : null;
    }

    private static List<?> listArgOrThrow(McpSchema.CallToolRequest request, String key) {
        List<?> value = listArg(request, key);
        if (value == null || value.isEmpty()) {
            throw new AppException("MCP_ARGUMENT_REQUIRED", "Argument required: " + key);
        }
        return value;
    }

    private static Map<?, ?> mapArg(McpSchema.CallToolRequest request, String key) {
        Object value = arg(request, key);
        return value instanceof Map<?, ?> map ? map : null;
    }

    private static UUID uuid(McpSchema.CallToolRequest request, String key) {
        Object value = arg(request, key);
        if (value == null || value.toString().isBlank()) {
            throw new AppException("MCP_ARGUMENT_REQUIRED", "Argument required: " + key);
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            throw new AppException("MCP_ARGUMENT_INVALID", "Argument is not a UUID: " + key);
        }
    }

    private static UUID uuidOrNull(Object value) {
        if (value == null || value.toString().isBlank()) {
            return null;
        }
        try {
            return UUID.fromString(value.toString());
        } catch (IllegalArgumentException exception) {
            throw new AppException("MCP_ARGUMENT_INVALID", "Argument is not a UUID: " + value);
        }
    }

    private static Integer intArgOrNull(McpSchema.CallToolRequest request, String key) {
        Object value = arg(request, key);
        return value instanceof Number number ? number.intValue() : null;
    }

    private static Boolean boolArgOrNull(McpSchema.CallToolRequest request, String key) {
        Object value = arg(request, key);
        return value instanceof Boolean b ? b : null;
    }

    /** 内联属性解析:enumValues 组装 ruleJson(与 ruleJson 互斥),sortOrder 允许缺省。 */
    private List<PropertyRequest> parseInlineProperties(McpSchema.CallToolRequest request) {
        List<?> rawList = listArg(request, "properties");
        if (rawList == null || rawList.isEmpty()) {
            return List.of();
        }
        List<PropertyRequest> properties = new ArrayList<>();
        for (Object raw : rawList) {
            if (!(raw instanceof Map<?, ?> item)) {
                throw new AppException("MCP_ARGUMENT_INVALID", "properties items must be objects");
            }
            if (str(item.get("dataType")) == null) {
                throw new AppException("MCP_ARGUMENT_INVALID", "dataType is required for each inline property");
            }
            properties.add(new PropertyRequest(
                    str(item.get("code")), str(item.get("name")), str(item.get("dataType")),
                    Boolean.TRUE.equals(item.get("required")),
                    ruleJsonFrom(item), str(item.get("sourceRef")),
                    item.get("sortOrder") instanceof Number number ? number.intValue() : null));
        }
        return properties;
    }

    /** enumValues -> {"enumValues":[...]};与显式 ruleJson 互斥;都没传返回 null。 */
    private String ruleJsonFrom(Map<?, ?> item) {
        List<?> enumValues = item.get("enumValues") instanceof List<?> list ? list : null;
        String ruleJson = item.get("ruleJson") == null ? null : item.get("ruleJson").toString();
        if (enumValues != null && ruleJson != null) {
            throw new AppException("MCP_ARGUMENT_INVALID", "Provide either enumValues or ruleJson, not both");
        }
        if (enumValues != null) {
            try {
                return objectMapper.writeValueAsString(Map.of("enumValues", enumValues));
            } catch (Exception exception) {
                throw new AppException("MCP_ARGUMENT_INVALID", "enumValues is not serializable");
            }
        }
        return ruleJson;
    }

    /** update_property 顶层的 ruleJson/enumValues 合并(与 parseInlineProperties 同规则)。 */
    private String ruleJsonArg(McpSchema.CallToolRequest request) {
        Map<Object, Object> source = new LinkedHashMap<>();
        source.put("enumValues", arg(request, "enumValues"));
        source.put("ruleJson", arg(request, "ruleJson"));
        return ruleJsonFrom(source);
    }

    /** 任意标量转 JSON 字符串字面量(null 保持 null),供 Precondition.value 等 String 字段使用。 */
    private static String jsonScalar(Object value) {
        if (value == null) {
            return null;
        }
        if (value instanceof String s) {
            return s;
        }
        if (value instanceof Number || value instanceof Boolean) {
            return String.valueOf(value);
        }
        try {
            return new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(value);
        } catch (Exception exception) {
            throw new AppException("MCP_ARGUMENT_INVALID", "Value is not a JSON scalar");
        }
    }

    private static String string(Object value) {
        return value == null ? null : value.toString();
    }
}
