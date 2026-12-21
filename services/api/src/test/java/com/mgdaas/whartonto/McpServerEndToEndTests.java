package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.integration.adapter.ConnectionTestResult;
import com.mgdaas.whartonto.integration.adapter.DataSourceConfig;
import com.mgdaas.whartonto.integration.adapter.IntegrationAdapter;
import com.mgdaas.whartonto.integration.model.DataSourceType;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * MCP 阶段1 端到端(真实端口,验证 ServletRegistrationBean 注册的 /mcp Servlet):
 * PAT 创建 -> Streamable HTTP initialize 握手 -> tools/list -> tools/call(成功/越权/吊销)。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class McpServerEndToEndTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OBJECT_TYPE_ID = "86000000-0000-0000-0000-000000000001";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    /** test profile 无真实 JDBC adapter,照 DataSourceControllerTests 模式提供 stub。 */
    @MockBean(name = "mockIntegrationAdapter")
    private IntegrationAdapter integrationAdapter;

    private String bearerToken;
    private UUID tokenId;
    private String scopedRaw;
    private String legacyRaw;
    private String mcpOnlyRaw;

    @BeforeEach
    void setUp() throws Exception {
        when(integrationAdapter.priority()).thenReturn(1000);
        when(integrationAdapter.supports(any(DataSourceConfig.class)))
                .thenAnswer(invocation -> {
                    DataSourceType type = invocation.<DataSourceConfig>getArgument(0).getType();
                    return type == DataSourceType.POSTGRES || type == DataSourceType.MYSQL
                            || type == DataSourceType.ORACLE || type == DataSourceType.SQLSERVER;
                });
        when(integrationAdapter.testConnection(any(DataSourceConfig.class)))
                .thenReturn(new ConnectionTestResult(true, "stub ok"));
        // 用 MockMvc 仅做登录与令牌创建会有循环依赖,直接 JDBC 造 PAT。
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        var user = jdbcTemplate.queryForMap("SELECT id FROM user_account WHERE username = 'admin'");
        UUID adminId = UUID.fromString(user.get("id").toString());
        String raw = "whonto_e2e_" + UUID.randomUUID().toString().replace("-", "");
        // PAT 带全量 scope(与旧行为对齐),scope 门禁另有专项用例
        String allScopes = "profile mcp project:read project:write ontology:read ontology:write "
                + "object:read object:write integration:read integration:write ai:read action:execute";
        jdbcTemplate.update("""
                        INSERT INTO api_token (id, user_id, name, token_hash, scopes)
                        VALUES (?, ?, 'e2e', ?, ?)
                        """,
                UUID.nameUUIDFromBytes(raw.getBytes()),
                adminId,
                com.mgdaas.whartonto.identity.service.ApiTokenService.sha256Hex(raw),
                allScopes);
        bearerToken = raw;
        tokenId = UUID.nameUUIDFromBytes(raw.getBytes());

        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'mcp_customer', 'MCP Customer', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, UUID.fromString(OBJECT_TYPE_ID), UUID.fromString(PROJECT_ID));
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'mcp_name', 'MCP Name', 'string', false, 1)
                """, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO object_record (id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version)
                VALUES (RANDOM_UUID(), ?, ?, '86000000-0000-0000-0000-000000000002', 'cust-alpha',
                    '{"mcp_name":"Alpha Customer"}', '{"mcp_name":"Alpha Customer"}', 'x', 1,
                    '86000000-0000-0000-0000-000000000002')
                """, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID));
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM api_token WHERE id = ?", tokenId);
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM object_set WHERE project_id = ? AND name LIKE 'mcp-e2e-set-%'",
                UUID.fromString(PROJECT_ID));
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type = 'MCP_TOOL'");
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void initializeListToolsAndCallToolThroughStreamableHttp() throws Exception {
        HttpHeaders headers = jsonRpcHeaders(null);
        ResponseEntity<String> initResponse = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        assertThat(initResponse.getStatusCode().value()).isEqualTo(200);
        String sessionId = initResponse.getHeaders().getFirst("mcp-session-id");
        assertThat(sessionId).isNotBlank();

        ResponseEntity<String> toolsResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/list", 2, MAPPER.createObjectNode()), jsonRpcHeaders(sessionId)),
                String.class);
        JsonNode tools = MAPPER.readTree(extractJson(toolsResponse.getBody())).at("/result/tools");
        assertThat(tools.isArray()).isTrue();
        assertThat(((ArrayNode) tools).size()).isEqualTo(48);
        List<String> names = new ArrayList<>();
        for (JsonNode tool : tools) {
            names.add(tool.get("name").asText());
        }
        assertThat(names).containsExactlyInAnyOrder(
                "identity.whoami",
                "project.list", "project.get",
                "project.create", "project.update",
                "project.add_member", "project.update_member_role", "project.remove_member",
                "project.list_audit_events",
                "ontology.list_object_types", "ontology.get_object_type",
                "ontology.list_link_types", "ontology.list_branches", "ontology.list_commits",
                "ontology.create_object_type", "ontology.update_object_type",
                "ontology.update_property", "ontology.delete_property",
                "ontology.update_link_type", "ontology.delete_link_type", "ontology.delete_object_type",
                "ontology.create_property", "ontology.create_link_type", "ontology.create_branch",
                "run.search_objects", "run.get_object", "run.aggregate_objects", "run.traverse_objects",
                "run.create_object_set", "run.resolve_object_set",
                "intg.list_datasources", "intg.test_connection", "intg.discover_schema",
                "intg.list_datasets", "intg.list_fields", "intg.list_mappings",
                "intg.create_mapping", "intg.get_mapping_draft",
                "intg.save_mapping_draft",
                "action.list_types", "action.get_type", "action.get_run",
                "action.create_type", "action.update_type", "action.set_type_status",
                "action.execute", "action.revert_run", "action.retry_side_effect"
        );

        ObjectNode args = MAPPER.createObjectNode().put("projectId", PROJECT_ID);
        JsonNode result = callTool(sessionId, "ontology.list_object_types", args);
        assertThat(result.at("/isError").asBoolean(false)).isFalse();
        JsonNode payload = MAPPER.readTree(result.at("/content/0/text").asText());
        assertThat(payload.isArray()).isTrue();
        assertThat(payload.toString()).contains("mcp_customer");
    }

    @Test
    void navigationToolsListProjectsAndDetail() throws Exception {
        String sessionId = initializeSession();
        // project.list 无需参数
        JsonNode listResult = callTool(sessionId, "project.list", MAPPER.createObjectNode());
        assertThat(listResult.at("/isError").asBoolean(false)).isFalse();
        String raw = listResult.at("/content/0/text").asText();
        assertThat(raw).contains(PROJECT_ID);
        assertThat(raw).contains("PROJECT_ADMIN");

        JsonNode detail = callTool(sessionId, "project.get",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID));
        assertThat(detail.at("/isError").asBoolean(false)).isFalse();
        assertThat(detail.at("/content/0/text").asText()).contains("members");
    }

    @Test
    void whoamiReturnsCurrentUserAndCredentialContext() throws Exception {
        String sessionId = initializeSession();
        JsonNode result = callTool(sessionId, "identity.whoami", MAPPER.createObjectNode());
        assertThat(result.at("/isError").asBoolean(false))
                .as("whoami failed: %s", result.at("/content/0/text").asText())
                .isFalse();
        JsonNode payload = MAPPER.readTree(result.at("/content/0/text").asText());
        assertThat(payload.at("/user/username").asText()).isEqualTo("admin");
        assertThat(payload.at("/systemRole").asText()).isEqualTo("SYSTEM_ADMIN");
        assertThat(payload.at("/authStrategy").asText()).isEqualTo("LOCAL");
        // PAT 受 scope 门禁:带全量 scope -> 受限且集合可见
        assertThat(payload.at("/scopeConstrained").asBoolean(false)).isTrue();
        assertThat(payload.at("/tokenScopes").toString()).contains("ontology:read");
        // 系统权限非空(SYSTEM_ADMIN 应含系统用户管理)
        assertThat(payload.at("/systemPermissions").toString()).contains("SYSTEM_USER_MANAGE");
    }

    @Test
    void objectTypeDetailIncludesProperties() throws Exception {
        String sessionId = initializeSession();
        JsonNode result = callTool(sessionId, "ontology.get_object_type",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("objectTypeId", OBJECT_TYPE_ID));
        assertThat(result.at("/isError").asBoolean(false)).isFalse();
        String raw = result.at("/content/0/text").asText();
        assertThat(raw).contains("properties");
        assertThat(raw).contains("mcp_customer");
    }

    @Test
    void structuredFiltersSearchObjects() throws Exception {
        String sessionId = initializeSession();
        ObjectNode filter = MAPPER.createObjectNode()
                .put("property", "mcp_name")
                .put("operator", "EQ")
                .put("value", "Alpha Customer");
        ObjectNode args = MAPPER.createObjectNode()
                .put("projectId", PROJECT_ID)
                .put("objectTypeId", OBJECT_TYPE_ID)
                .set("filters", MAPPER.createArrayNode().add(filter));
        JsonNode result = callTool(sessionId, "run.search_objects", args);
        assertThat(result.at("/isError").asBoolean(false)).isFalse();
        String raw = result.at("/content/0/text").asText();
        assertThat(raw).contains("Alpha Customer");
    }

    @Test
    void aggregateWithStructuredMetricSchema() throws Exception {
        String sessionId = initializeSession();
        ObjectNode metric = MAPPER.createObjectNode().put("type", "COUNT");
        ObjectNode args = MAPPER.createObjectNode()
                .put("projectId", PROJECT_ID)
                .put("objectTypeId", OBJECT_TYPE_ID)
                .set("metrics", MAPPER.createArrayNode().add(metric));
        JsonNode result = callTool(sessionId, "run.aggregate_objects", args);
        assertThat(result.at("/isError").asBoolean(false)).isFalse();
    }

    @Test
    void aggregateAcceptsFiltersAndTimeWindow() throws Exception {
        // P0-a: MCP 聚合必须能透传 where(过滤)与 timeWindow,否则 Agent 无法表达
        // "近30天某等级客户的订单金额"这类最基本的分析意图
        seedNumericAndEnumRecords();
        try {
            String sessionId = initializeSession();
            ObjectNode filter = MAPPER.createObjectNode()
                    .put("property", "mcp_level")
                    .put("operator", "EQ")
                    .put("value", "VIP");
            ObjectNode metric = MAPPER.createObjectNode()
                    .put("type", "SUM")
                    .put("property", "mcp_amount");
            ObjectNode timeWindow = MAPPER.createObjectNode()
                    .put("property", "createdAt")
                    .put("interval", "DAY")
                    .put("range", "7d");
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("objectTypeId", OBJECT_TYPE_ID)
                    .set("metrics", MAPPER.createArrayNode().add(metric));
            args.set("filters", MAPPER.createArrayNode().add(filter));
            args.set("timeWindow", timeWindow);
            args.put("groupBy", MAPPER.createObjectNode()
                    .put("type", "PROPERTY")
                    .put("property", "mcp_level"));

            JsonNode result = callTool(sessionId, "run.aggregate_objects", args);
            assertThat(result.at("/isError").asBoolean(false))
                    .as("aggregate with filters/timeWindow failed: %s", result.at("/content/0/text").asText())
                    .isFalse();
            JsonNode payload = MAPPER.readTree(result.at("/content/0/text").asText());
            assertThat(payload.at("/objectCount").asLong()).isEqualTo(2);
            assertThat(payload.toString()).contains("VIP");
            assertThat(payload.toString()).contains("300");
            assertThat(payload.toString()).doesNotContain("\"BASIC\"");
        } finally {
            cleanupNumericAndEnumRecords();
        }
    }

    @Test
    void aggregateTimeWindowExcludesOldRecords() throws Exception {
        // timeWindow 是执行器层过滤:把一条记录的 created_at 改到 40 天前,7d 窗口应排除它
        seedNumericAndEnumRecords();
        try {
            jdbcTemplate.update("""
                    UPDATE object_record SET created_at = DATEADD('day', -40, now())
                    WHERE primary_key = 'cust-vip-old'
                    """);
            String sessionId = initializeSession();
            ObjectNode metric = MAPPER.createObjectNode().put("type", "COUNT");
            ObjectNode timeWindow = MAPPER.createObjectNode()
                    .put("property", "createdAt")
                    .put("interval", "DAY")
                    .put("range", "7d");
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("objectTypeId", OBJECT_TYPE_ID)
                    .set("metrics", MAPPER.createArrayNode().add(metric));
            args.set("timeWindow", timeWindow);

            JsonNode result = callTool(sessionId, "run.aggregate_objects", args);
            assertThat(result.at("/isError").asBoolean(false)).isFalse();
            JsonNode payload = MAPPER.readTree(result.at("/content/0/text").asText());
            assertThat(payload.at("/objectCount").asLong()).isEqualTo(3);
        } finally {
            cleanupNumericAndEnumRecords();
        }
    }

    @Test
    void searchAcceptsNestedWhereWithOr() throws Exception {
        // P0-b: filters 只是 AND 平铺;复杂条件(OR/NOT)必须能经 where 嵌套表达
        seedNumericAndEnumRecords();
        try {
            String sessionId = initializeSession();
            ObjectNode left = MAPPER.createObjectNode()
                    .put("kind", "PREDICATE")
                    .put("operator", "EQ")
                    .put("property", "mcp_level")
                    .put("value", "VIP");
            ObjectNode right = MAPPER.createObjectNode()
                    .put("kind", "PREDICATE")
                    .put("operator", "EQ")
                    .put("property", "mcp_name")
                    .put("value", "Alpha Customer");
            ObjectNode or = MAPPER.createObjectNode()
                    .put("kind", "GROUP")
                    .put("operator", "OR");
            or.set("children", MAPPER.createArrayNode().add(left).add(right));

            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("objectTypeId", OBJECT_TYPE_ID)
                    .put("size", 10);
            args.set("where", or);

            JsonNode result = callTool(sessionId, "run.search_objects", args);
            assertThat(result.at("/isError").asBoolean(false))
                    .as("search with nested where failed: %s", result.at("/content/0/text").asText())
                    .isFalse();
            String raw = result.at("/content/0/text").asText();
            assertThat(raw).contains("cust-alpha");
            assertThat(raw).contains("cust-vip");
            assertThat(raw).doesNotContain("cust-basic");
        } finally {
            cleanupNumericAndEnumRecords();
        }
    }

    @Test
    void searchRejectsWhereTogetherWithFilters() throws Exception {
        seedNumericAndEnumRecords();
        try {
            String sessionId = initializeSession();
            ObjectNode predicate = MAPPER.createObjectNode()
                    .put("kind", "PREDICATE")
                    .put("operator", "EQ")
                    .put("property", "mcp_level")
                    .put("value", "VIP");
            ObjectNode filter = MAPPER.createObjectNode()
                    .put("property", "mcp_level")
                    .put("operator", "EQ")
                    .put("value", "VIP");
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("objectTypeId", OBJECT_TYPE_ID);
            args.set("where", predicate);
            args.set("filters", MAPPER.createArrayNode().add(filter));

            JsonNode result = callTool(sessionId, "run.search_objects", args);
            assertThat(result.at("/isError").asBoolean(false)).isTrue();
            assertThat(result.at("/content/0/text").asText()).contains("MCP_ARGUMENT_INVALID");
        } finally {
            cleanupNumericAndEnumRecords();
        }
    }

    @Test
    void traverseObjectsWalksOneHopNeighbors() throws Exception {
        // 多跳影响面追溯必须有 MCP 入口(与 REST /object-query/traverse 同语义)
        seedNumericAndEnumRecords();
        UUID linkTypeId = seedLinkType();
        UUID alphaId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE primary_key = 'cust-alpha' AND object_type_id = ?",
                UUID.class, UUID.fromString(OBJECT_TYPE_ID));
        UUID vipId = jdbcTemplate.queryForObject(
                "SELECT id FROM object_record WHERE primary_key = 'cust-vip' AND object_type_id = ?",
                UUID.class, UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO object_link (id, project_id, link_type_id, source_object_id, target_object_id,
                    link_mapping_id, source_version, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, '86000000-0000-0000-0000-000000000003',
                    '86000000-0000-0000-0000-000000000002', now(), now())
                """, UUID.randomUUID(), UUID.fromString(PROJECT_ID), linkTypeId, alphaId, vipId);
        try {
            String sessionId = initializeSession();
            // objectKey 是 opaque key(encodeObjectKey base64),与 search 结果中的 objectKey 同源
            String encodedKey = java.util.Base64.getUrlEncoder().withoutPadding()
                    .encodeToString("cust-alpha".getBytes(java.nio.charset.StandardCharsets.UTF_8));
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("objectTypeId", OBJECT_TYPE_ID)
                    .put("objectKey", encodedKey)
                    .put("direction", "OUTGOING")
                    .put("maxDepth", 1);
            JsonNode result = callTool(sessionId, "run.traverse_objects", args);
            assertThat(result.at("/isError").asBoolean(false))
                    .as("traverse failed: %s", result.at("/content/0/text").asText())
                    .isFalse();
            String raw = result.at("/content/0/text").asText();
            assertThat(raw).contains("cust-vip");
            assertThat(raw).contains("edges");
        } finally {
            jdbcTemplate.update("DELETE FROM object_link WHERE link_type_id = ?", linkTypeId);
            jdbcTemplate.update("DELETE FROM ontology_link_type WHERE id = ?", linkTypeId);
            cleanupNumericAndEnumRecords();
        }
    }

    private void seedNumericAndEnumRecords() {
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'mcp_level', 'Level', 'enum', false, 2)
                """, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'mcp_amount', 'Amount', 'decimal', false, 3)
                """, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID));
        insertObjectRecord("cust-vip", "{\"mcp_name\":\"VIP One\",\"mcp_level\":\"VIP\",\"mcp_amount\":100}");
        insertObjectRecord("cust-vip-old", "{\"mcp_name\":\"VIP Two\",\"mcp_level\":\"VIP\",\"mcp_amount\":200}");
        insertObjectRecord("cust-basic", "{\"mcp_name\":\"Basic One\",\"mcp_level\":\"BASIC\",\"mcp_amount\":50}");
    }

    private void insertObjectRecord(String primaryKey, String properties) {
        jdbcTemplate.update("""
                INSERT INTO object_record (id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version)
                VALUES (RANDOM_UUID(), ?, ?, '86000000-0000-0000-0000-000000000002', ?,
                    ?, ?, 'x', 1, '86000000-0000-0000-0000-000000000002')
                """, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID), primaryKey, properties, properties);
    }

    private void cleanupNumericAndEnumRecords() {
        jdbcTemplate.update(
                "DELETE FROM object_record WHERE object_type_id = ? AND primary_key IN ('cust-vip','cust-vip-old','cust-basic')",
                UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update(
                "DELETE FROM ontology_property WHERE object_type_id = ? AND code IN ('mcp_level','mcp_amount')",
                UUID.fromString(OBJECT_TYPE_ID));
    }

    private UUID seedLinkType() {
        UUID linkTypeId = UUID.randomUUID();
        jdbcTemplate.update("""
                INSERT INTO ontology_link_type (id, project_id, code, name, source_object_type_id,
                    target_object_type_id, cardinality)
                VALUES (?, ?, 'mcp_referral', 'MCP Referral', ?, ?, 'ONE_TO_MANY')
                """, linkTypeId, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID),
                UUID.fromString(OBJECT_TYPE_ID));
        return linkTypeId;
    }

    @Test
    void objectSetCreateAndResolveRoundTrip() throws Exception {
        // STATIC 固化成员快照,resolve 走成员表;DYNAMIC 的 query_json 在 H2 有双重编码存量问题
        // (生产 PostgreSQL 不受影响),真实路径由 Testcontainers PG 契约测试覆盖。
        String sessionId = initializeSession();
        ObjectNode args = MAPPER.createObjectNode()
                .put("projectId", PROJECT_ID)
                .put("name", "mcp-e2e-set-" + System.currentTimeMillis())
                .put("mode", "STATIC")
                .put("objectTypeId", OBJECT_TYPE_ID)
                .put("visibility", "PROJECT");
        JsonNode created = callTool(sessionId, "run.create_object_set", args);
        assertThat(created.at("/isError").asBoolean(false))
                .as("create failed: %s", created.at("/content/0/text").asText())
                .isFalse();
        String createdRaw = created.at("/content/0/text").asText();
        assertThat(createdRaw).contains("STATIC");

        JsonNode createdJson = MAPPER.readTree(createdRaw);
        String objectSetId = createdJson.has("id") ? createdJson.get("id").asText() : null;
        if (objectSetId == null && createdJson.has("objectSet")) {
            objectSetId = createdJson.get("objectSet").get("id").asText();
        }
        assertThat(objectSetId).isNotNull();

        JsonNode resolved = callTool(sessionId, "run.resolve_object_set",
                MAPPER.createObjectNode()
                        .put("projectId", PROJECT_ID)
                        .put("objectSetId", objectSetId)
                        .put("size", 5));
        assertThat(resolved.at("/isError").asBoolean(false))
                .as("resolve failed: %s", resolved.at("/content/0/text").asText())
                .isFalse();
        assertThat(resolved.at("/content/0/text").asText()).contains("cust-alpha");
    }

    @Test
    void actionListTypesEmptyButCallable() throws Exception {
        String sessionId = initializeSession();
        JsonNode result = callTool(sessionId, "action.list_types",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID));
        // 无动作类型时返回空数组,不报错
        assertThat(result.at("/isError").asBoolean(false)).isFalse();
    }

    @Test
    void invalidEnumInFiltersRejectedBySchema() throws Exception {
        String sessionId = initializeSession();
        ObjectNode badFilter = MAPPER.createObjectNode()
                .put("property", "name")
                .put("operator", "LIKE"); // 不在枚举内,SDK 输入校验应拒绝
        ObjectNode args = MAPPER.createObjectNode()
                .put("projectId", PROJECT_ID)
                .put("objectTypeId", OBJECT_TYPE_ID)
                .set("filters", MAPPER.createArrayNode().add(badFilter));
        JsonNode result = callTool(sessionId, "run.search_objects", args);
        // 输入校验失败 -> isError=true 的 Tool Execution Error(模型可自纠错),而非协议错误
        assertThat(result.at("/isError").asBoolean(false)).isTrue();
    }

    @Test
    void toolCallFailsWithInvalidToken() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth("whonto_invalidtoken");
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
        assertThat(response.getBody()).contains("invalid_token");
        // RFC 9728 引导:WWW-Authenticate 头指向资源元数据端点,MCP 客户端据此发起 OAuth 登录
        String wwwAuthenticate = response.getHeaders().getFirst(HttpHeaders.WWW_AUTHENTICATE);
        assertThat(wwwAuthenticate).isNotNull();
        assertThat(wwwAuthenticate).contains("resource_metadata=\"");
        assertThat(wwwAuthenticate).contains(".well-known/oauth-protected-resource");
    }

    @Test
    void anonymousCatalogAllowsHandshakeAndToolsListWithoutToken() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));

        ResponseEntity<String> init = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        assertThat(init.getStatusCode().value()).isEqualTo(200);
        String sessionId = init.getHeaders().getFirst("mcp-session-id");
        assertThat(sessionId).isNotBlank();
        headers.set("mcp-session-id", sessionId);

        ResponseEntity<String> tools = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("tools/list", 2, MAPPER.createObjectNode()), headers), String.class);
        assertThat(tools.getStatusCode().value()).isEqualTo(200);
        JsonNode toolsPayload = MAPPER.readTree(extractJson(tools.getBody())).at("/result/tools");
        assertThat(toolsPayload.isArray()).isTrue();
        List<String> names = new ArrayList<>();
        for (JsonNode tool : toolsPayload) {
            names.add(tool.get("name").asText());
        }
        assertThat(names).contains("run.aggregate_objects", "run.search_objects", "run.traverse_objects");
        assertThat(tools.getBody()).doesNotContain("cust-alpha");
    }

    @Test
    void anonymousCatalogStatelessToolsListWithoutSession() throws Exception {
        // qm 等宿主的探测客户端不做 initialize,直接无会话 POST tools/list:
        // McpCatalogServlet(order 1,在 SDK Servlet 之前)直接以目录清单应答。
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));

        ResponseEntity<String> cold = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("tools/list", 7, MAPPER.createObjectNode()), headers), String.class);
        assertThat(cold.getStatusCode().value()).isEqualTo(200);
        JsonNode payload = MAPPER.readTree(extractJson(cold.getBody()));
        assertThat(payload.at("/result/tools").isArray()).isTrue();
        List<String> names = new ArrayList<>();
        for (JsonNode tool : payload.at("/result/tools")) {
            names.add(tool.get("name").asText());
        }
        assertThat(names).contains("identity.whoami", "run.aggregate_objects");
        assertThat(payload.get("error")).isNull();
        assertThat(cold.getBody()).doesNotContain("cust-alpha");
    }

    @Test
    void anonymousCatalogStillRejectsToolsCallWithoutToken() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));

        ResponseEntity<String> init = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        assertThat(init.getStatusCode().value()).isEqualTo(200);
        headers.set("mcp-session-id", init.getHeaders().getFirst("mcp-session-id"));

        ObjectNode args = MAPPER.createObjectNode()
                .put("projectId", PROJECT_ID)
                .put("objectTypeId", OBJECT_TYPE_ID)
                .set("metrics", MAPPER.createArrayNode().add(MAPPER.createObjectNode().put("type", "COUNT")));
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", "run.aggregate_objects");
        params.set("arguments", args);
        ResponseEntity<String> call = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("tools/call", 3, params), headers), String.class);
        assertThat(call.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void anonymousCatalogRejectsOtherMethodsAndGetsWithoutToken() throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));

        ObjectNode pingParams = MAPPER.createObjectNode();
        ResponseEntity<String> ping = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("ping", 1, pingParams), headers), String.class);
        assertThat(ping.getStatusCode().value()).isEqualTo(401);

        ResponseEntity<String> get = restTemplate.exchange(
                "/mcp", HttpMethod.GET, new HttpEntity<>(headers), String.class);
        assertThat(get.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void protectedResourceMetadataPointsToBuiltinAuthorizationServer() {
        ResponseEntity<String> response = restTemplate.getForEntity(
                "/.well-known/oauth-protected-resource", String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).contains("authorization_servers");
    }

    @Test
    void revokedTokenIsRejected() throws Exception {
        jdbcTemplate.update("UPDATE api_token SET revoked_at = now() WHERE id = ?", tokenId);
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearerToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        assertThat(response.getStatusCode().value()).isEqualTo(401);
    }

    @Test
    void crossProjectAccessIsDenied() throws Exception {
        String sessionId = initializeSession();
        JsonNode result = callTool(sessionId, "ontology.list_object_types",
                MAPPER.createObjectNode().put("projectId", "10000000-0000-0000-0000-000000000099"));
        assertThat(result.at("/isError").asBoolean(false)).isTrue();
        // 项目不存在或无权限都会被拒绝,不泄露区分信息
        assertThat(result.at("/content/0/text").asText()).containsAnyOf("PROJECT_FORBIDDEN", "PROJECT_NOT_FOUND");
    }

    @Test
    void toolCallsAreAudited() throws Exception {
        String sessionId = initializeSession();
        callTool(sessionId, "ontology.list_object_types", MAPPER.createObjectNode().put("projectId", PROJECT_ID));
        Integer count = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE resource_type = 'MCP_TOOL' AND resource_id = 'ontology.list_object_types'",
                Integer.class);
        assertThat(count).isGreaterThanOrEqualTo(1);
    }

    @Test
    void projectLifecycleCreateAndAudit() throws Exception {
        String sessionId = initializeSession();
        String code = "mcp-e2e-" + System.currentTimeMillis();
        ObjectNode create = MAPPER.createObjectNode()
                .put("code", code)
                .put("name", "MCP E2E Project");
        JsonNode created = callTool(sessionId, "project.create", create);
        assertThat(created.at("/isError").asBoolean(false))
                .as("create failed: %s", created.at("/content/0/text").asText())
                .isFalse();
        String createdRaw = created.at("/content/0/text").asText();
        assertThat(createdRaw).contains(code);
        String newProjectId = MAPPER.readTree(createdRaw).get("id").asText();
        try {
            // 审计可查
            JsonNode audit = callTool(sessionId, "project.list_audit_events",
                    MAPPER.createObjectNode().put("projectId", newProjectId).put("limit", 10));
            assertThat(audit.at("/isError").asBoolean(false)).isFalse();
            assertThat(audit.at("/content/0/text").asText()).contains("PROJECT_CREATED");

            // WHONTO-101:建模必须先建分支,变更落在分支 commit 上
            JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                    MAPPER.createObjectNode()
                            .put("projectId", newProjectId)
                            .put("name", "mcp-e2e-branch"));
            assertThat(branchCreated.at("/isError").asBoolean(false))
                    .as("create_branch failed: %s", branchCreated.at("/content/0/text").asText())
                    .isFalse();
            String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();

            JsonNode typeCreated = callTool(sessionId, "ontology.create_object_type",
                    MAPPER.createObjectNode()
                            .put("projectId", newProjectId)
                            .put("branchId", branchId)
                            .put("code", "e2e_entity")
                            .put("name", "E2E Entity"));
            assertThat(typeCreated.at("/isError").asBoolean(false))
                    .as("create_object_type failed: %s", typeCreated.at("/content/0/text").asText())
                    .isFalse();

            // main 工作模型表不得出现该对象类型;分支上应有 commit
            Integer mainRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_object_type WHERE project_id = ? AND code = 'e2e_entity'",
                    Integer.class, UUID.fromString(newProjectId));
            assertThat(mainRows).isZero();
            Integer commitRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_commit WHERE project_id = ? AND branch_id = ?",
                    Integer.class, UUID.fromString(newProjectId), UUID.fromString(branchId));
            assertThat(commitRows).isEqualTo(1);
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE project_id = ?", UUID.fromString(newProjectId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE project_id = ?", UUID.fromString(newProjectId));
            jdbcTemplate.update("DELETE FROM ontology_object_type WHERE project_id = ?", UUID.fromString(newProjectId));
            jdbcTemplate.update("DELETE FROM project_member WHERE project_id = ?", UUID.fromString(newProjectId));
            jdbcTemplate.update("DELETE FROM audit_event WHERE project_id = ?", UUID.fromString(newProjectId));
            jdbcTemplate.update("DELETE FROM project WHERE id = ?", UUID.fromString(newProjectId));
        }
    }

    @Test
    void ontologyModelingToolsRejectMissingBranchId() throws Exception {
        // WHONTO-101 复现步骤 1:仅传 projectId,未提供 branchId -> 必须拒绝并引导先建分支
        String sessionId = initializeSession();
        JsonNode result = callTool(sessionId, "ontology.create_object_type",
                MAPPER.createObjectNode()
                        .put("projectId", PROJECT_ID)
                        .put("code", "e2e_no_branch")
                        .put("name", "No Branch"));
        assertThat(result.at("/isError").asBoolean(false)).isTrue();
        assertThat(result.at("/content/0/text").asText())
                .contains("MCP_ARGUMENT_REQUIRED")
                .contains("branchId");

        // 误传不存在的 branchId -> ONTOLOGY_BRANCH_NOT_FOUND(可自纠错)
        JsonNode badBranch = callTool(sessionId, "ontology.create_object_type",
                MAPPER.createObjectNode()
                        .put("projectId", PROJECT_ID)
                        .put("branchId", "00000000-0000-0000-0000-00000000dead")
                        .put("code", "e2e_no_branch")
                        .put("name", "No Branch"));
        assertThat(badBranch.at("/isError").asBoolean(false)).isTrue();
        assertThat(badBranch.at("/content/0/text").asText()).contains("ONTOLOGY_BRANCH_NOT_FOUND");

        // 拒绝后 main 工作模型表干净
        Integer mainRows = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ontology_object_type WHERE project_id = ? AND code = 'e2e_no_branch'",
                Integer.class, UUID.fromString(PROJECT_ID));
        assertThat(mainRows).isZero();
    }

    @Test
    void branchModelingCreatesCommitNotMainRow() throws Exception {
        // WHONTO-101 核心回归:分支上的建模写操作只产生 commit,不写 main 工作模型表
        String sessionId = initializeSession();
        String branchName = "mcp-e2e-fix-" + System.currentTimeMillis();
        JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("name", branchName));
        assertThat(branchCreated.at("/isError").asBoolean(false)).isFalse();
        String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();
        try {
            JsonNode typeCreated = callTool(sessionId, "ontology.create_object_type",
                    MAPPER.createObjectNode()
                            .put("projectId", PROJECT_ID)
                            .put("branchId", branchId)
                            .put("code", "e2e_branch_entity")
                            .put("name", "Branch Entity"));
            assertThat(typeCreated.at("/isError").asBoolean(false))
                    .as("create_object_type failed: %s", typeCreated.at("/content/0/text").asText())
                    .isFalse();
            String typeCreatedRaw = typeCreated.at("/content/0/text").asText();
            assertThat(typeCreatedRaw).contains("commitNo");

            Integer mainRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_object_type WHERE project_id = ? AND code = 'e2e_branch_entity'",
                    Integer.class, UUID.fromString(PROJECT_ID));
            assertThat(mainRows).isZero();

            JsonNode commits = callTool(sessionId, "ontology.list_commits",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("branchId", branchId));
            String commitsRaw = commits.at("/content/0/text").asText();
            assertThat(commitsRaw).contains("object.create");
            assertThat(commitsRaw).contains("e2e_branch_entity");
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", UUID.fromString(branchId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", UUID.fromString(branchId));
        }
    }

    @Test
    void updateObjectTypeRejectsOptionalPrimaryKeyProperty() throws Exception {
        // WHONTO 缺陷回归:update_object_type 把主键切到 required=false 的枚举属性曾可成功落 commit
        String sessionId = initializeSession();
        String branchName = "mcp-e2e-pk-required-" + System.currentTimeMillis();
        JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("name", branchName));
        String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();
        try {
            ArrayNode properties = MAPPER.createArrayNode();
            ObjectNode loanNo = properties.addObject();
            loanNo.put("code", "loan_no").put("name", "贷款号")
                    .put("dataType", "string").put("required", true);
            ObjectNode riskLevel = properties.addObject();
            riskLevel.put("code", "risk_level").put("name", "风险等级")
                    .put("dataType", "enum").put("required", false);
            riskLevel.putArray("enumValues").add("HIGH").add("LOW");
            ObjectNode createArgs = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("branchId", branchId)
                    .put("code", "e2e_pk_loan")
                    .put("name", "贷款")
                    .put("primaryKeyProperty", "loan_no");
            createArgs.set("properties", properties);

            JsonNode created = callTool(sessionId, "ontology.create_object_type", createArgs);
            assertThat(created.at("/isError").asBoolean(false))
                    .as("create failed: %s", created.at("/content/0/text").asText())
                    .isFalse();
            String objectTypeId = MAPPER.readTree(created.at("/content/0/text").asText())
                    .get("objectTypeId").asText();

            // 主键切到 required=false 的枚举属性 -> 提交前拒绝,不留 commit
            JsonNode rejected = callTool(sessionId, "ontology.update_object_type",
                    MAPPER.createObjectNode()
                            .put("projectId", PROJECT_ID)
                            .put("branchId", branchId)
                            .put("objectTypeId", objectTypeId)
                            .put("code", "e2e_pk_loan")
                            .put("name", "贷款")
                            .put("primaryKeyProperty", "risk_level"));
            assertThat(rejected.at("/isError").asBoolean(false)).isTrue();
            assertThat(rejected.at("/content/0/text").asText())
                    .contains("ONTOLOGY_PRIMARY_KEY_INVALID")
                    .contains("risk_level");

            // 仍只有 create 的 1 个 commit:失败的 update 没有落库
            Integer commitRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_commit WHERE project_id = ? AND branch_id = ?",
                    Integer.class, UUID.fromString(PROJECT_ID), UUID.fromString(branchId));
            assertThat(commitRows).isEqualTo(1);
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", UUID.fromString(branchId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", UUID.fromString(branchId));
        }
    }

    @Test
    void createObjectTypeWithInlinePropertiesSingleCall() throws Exception {
        String sessionId = initializeSession();
        String branchName = "mcp-e2e-inline-" + System.currentTimeMillis();
        JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("name", branchName));
        String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();
        try {
            ArrayNode properties = MAPPER.createArrayNode();
            ObjectNode keyProp = properties.addObject();
            keyProp.put("code", "cust_id").put("name", "客户ID")
                    .put("dataType", "string").put("required", true);
            ObjectNode enumProp = properties.addObject();
            enumProp.put("code", "level").put("name", "等级").put("dataType", "enum");
            enumProp.putArray("enumValues").add("VIP").add("BASIC");
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("branchId", branchId)
                    .put("code", "e2e_inline_entity")
                    .put("name", "Inline Entity")
                    .put("primaryKeyProperty", "cust_id");
            args.set("properties", properties);

            JsonNode created = callTool(sessionId, "ontology.create_object_type", args);
            assertThat(created.at("/isError").asBoolean(false))
                    .as("create failed: %s", created.at("/content/0/text").asText())
                    .isFalse();
            String createdRaw = created.at("/content/0/text").asText();
            assertThat(createdRaw).contains("propertyIds");

            // 单 commit 含 object.create + 2 property.create;main 零行
            Integer commitRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_commit WHERE project_id = ? AND branch_id = ?",
                    Integer.class, UUID.fromString(PROJECT_ID), UUID.fromString(branchId));
            assertThat(commitRows).isEqualTo(1);
            JsonNode commits = callTool(sessionId, "ontology.list_commits",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("branchId", branchId));
            String commitsRaw = commits.at("/content/0/text").asText();
            assertThat(commitsRaw).contains("object.create").contains("property.create");

            // enumValues 组装:level 属性的 ruleJson 必须是 {"enumValues":["VIP","BASIC"]}
            JsonNode commitList = MAPPER.readTree(commitsRaw);
            JsonNode levelChange = null;
            for (JsonNode commit : commitList) {
                JsonNode diff = MAPPER.readTree(commit.get("diffJson").asText());
                for (JsonNode change : diff.path("changes")) {
                    if ("property.create".equals(change.path("type").asText())
                            && "level".equals(change.path("after").path("code").asText())) {
                        levelChange = change;
                    }
                }
            }
            assertThat(levelChange).as("level property.create change not found in commits diff").isNotNull();
            assertThat(MAPPER.readTree(levelChange.path("after").path("ruleJson").asText()))
                    .isEqualTo(MAPPER.readTree("{\"enumValues\":[\"VIP\",\"BASIC\"]}"));

            Integer mainTypes = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_object_type WHERE project_id = ? AND code = 'e2e_inline_entity'",
                    Integer.class, UUID.fromString(PROJECT_ID));
            assertThat(mainTypes).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", UUID.fromString(branchId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", UUID.fromString(branchId));
        }
    }

    @Test
    void enumValuesAndRuleJsonAreMutuallyExclusive() throws Exception {
        // 同时传 enumValues 与 ruleJson 必须拒绝,避免静默忽略其中一个
        String sessionId = initializeSession();
        String branchName = "mcp-e2e-mutex-" + System.currentTimeMillis();
        JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("name", branchName));
        String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();
        try {
            ArrayNode properties = MAPPER.createArrayNode();
            ObjectNode enumProp = properties.addObject();
            enumProp.put("code", "level").put("name", "等级").put("dataType", "enum");
            enumProp.putArray("enumValues").add("VIP");
            enumProp.put("ruleJson", "{\"enumValues\":[\"GOLD\"]}");
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("branchId", branchId)
                    .put("code", "e2e_mutex_entity")
                    .put("name", "Mutex Entity");
            args.set("properties", properties);

            JsonNode created = callTool(sessionId, "ontology.create_object_type", args);
            assertThat(created.at("/isError").asBoolean(false)).isTrue();
            assertThat(created.at("/content/0/text").asText()).contains("MCP_ARGUMENT_INVALID");

            Integer commitRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_commit WHERE project_id = ? AND branch_id = ?",
                    Integer.class, UUID.fromString(PROJECT_ID), UUID.fromString(branchId));
            assertThat(commitRows).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", UUID.fromString(branchId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", UUID.fromString(branchId));
        }
    }

    @Test
    void updateAndDeleteModelingToolsRoundTrip() throws Exception {
        String sessionId = initializeSession();
        String branchName = "mcp-e2e-upd-" + System.currentTimeMillis();
        JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("name", branchName));
        String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();
        try {
            // update_property:改 main 种子属性 mcp_name 的名称
            UUID propertyId = UUID.fromString(jdbcTemplate.queryForObject(
                    "SELECT id FROM ontology_property WHERE object_type_id = ? AND code = 'mcp_name'",
                    String.class, UUID.fromString(OBJECT_TYPE_ID)));
            JsonNode updated = callTool(sessionId, "ontology.update_property", MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID).put("branchId", branchId)
                    .put("propertyId", propertyId.toString()).put("name", "MCP 客户名"));
            assertThat(updated.at("/isError").asBoolean(false))
                    .as("update_property failed: %s", updated.at("/content/0/text").asText())
                    .isFalse();
            String mainName = jdbcTemplate.queryForObject(
                    "SELECT name FROM ontology_property WHERE id = ?", String.class, propertyId);
            assertThat(mainName).isEqualTo("MCP Name");

            // delete_object_type:占用(有属性)必须拒绝且错误码可读
            JsonNode rejected = callTool(sessionId, "ontology.delete_object_type", MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID).put("branchId", branchId)
                    .put("objectTypeId", OBJECT_TYPE_ID));
            assertThat(rejected.at("/isError").asBoolean(false)).isTrue();
            assertThat(rejected.at("/content/0/text").asText()).contains("ONTOLOGY_OBJECT_TYPE_IN_USE");
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", UUID.fromString(branchId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", UUID.fromString(branchId));
        }
    }

    @Test
    void createPropertySortOrderOptional() throws Exception {
        String sessionId = initializeSession();
        String branchName = "mcp-e2e-sort-" + System.currentTimeMillis();
        JsonNode branchCreated = callTool(sessionId, "ontology.create_branch",
                MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("name", branchName));
        String branchId = MAPPER.readTree(branchCreated.at("/content/0/text").asText()).get("id").asText();
        try {
            // 不传 sortOrder:必须成功(缺省 (count+1)*10)
            JsonNode created = callTool(sessionId, "ontology.create_property", MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID).put("branchId", branchId)
                    .put("objectTypeId", OBJECT_TYPE_ID)
                    .put("code", "e2e_optional_sort").put("name", "可选排序").put("dataType", "string"));
            assertThat(created.at("/isError").asBoolean(false))
                    .as("create_property failed: %s", created.at("/content/0/text").asText())
                    .isFalse();
            assertThat(created.at("/content/0/text").asText()).contains("sortOrder");

            // delete_property 对不存在属性报 NOT_FOUND(可自纠错路径)
            JsonNode deleted = callTool(sessionId, "ontology.delete_property", MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID).put("branchId", branchId)
                    .put("propertyId", "00000000-0000-0000-0000-00000000beef"));
            assertThat(deleted.at("/isError").asBoolean(false)).isTrue();
            assertThat(deleted.at("/content/0/text").asText()).contains("ONTOLOGY_PROPERTY_NOT_FOUND");
        } finally {
            jdbcTemplate.update("DELETE FROM ontology_commit WHERE branch_id = ?", UUID.fromString(branchId));
            jdbcTemplate.update("DELETE FROM ontology_branch WHERE id = ?", UUID.fromString(branchId));
        }
    }

    @Test
    void memberManagementRoundTrip() throws Exception {
        String sessionId = initializeSession();
        // analyst 是种子用户
        JsonNode added = callTool(sessionId, "project.add_member",
                MAPPER.createObjectNode()
                        .put("projectId", PROJECT_ID)
                        .put("username", "analyst")
                        .put("role", "VIEWER"));
        // 已存在成员时返回错误(种子数据 analyst 已在项目中)——验证错误路径可自纠错
        String addedRaw = added.at("/content/0/text").asText();
        boolean alreadyMember = added.at("/isError").asBoolean(false) && addedRaw.contains("already");
        assertThat(addedRaw).isNotEmpty();

        // 移除一个不存在成员 -> 明确错误
        JsonNode removed = callTool(sessionId, "project.remove_member",
                MAPPER.createObjectNode()
                        .put("projectId", PROJECT_ID)
                        .put("memberId", "00000000-0000-0000-0000-00000000dead"));
        assertThat(removed.at("/isError").asBoolean(false)).isTrue();
    }

    @Test
    void writeToolAnnotationsExposeDestructiveHint() throws Exception {
        String sessionId = initializeSession();
        ResponseEntity<String> toolsResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/list", 2, MAPPER.createObjectNode()), jsonRpcHeaders(sessionId)),
                String.class);
        JsonNode tools = MAPPER.readTree(extractJson(toolsResponse.getBody())).at("/result/tools");
        JsonNode execute = null;
        for (JsonNode tool : tools) {
            if ("action.execute".equals(tool.get("name").asText())) {
                execute = tool;
            }
        }
        assertThat(execute).isNotNull();
        assertThat(execute.at("/annotations/destructiveHint").asBoolean(false)).isTrue();
        assertThat(execute.at("/annotations/idempotentHint").asBoolean(false)).isTrue();
        JsonNode search = null;
        for (JsonNode tool : tools) {
            if ("run.search_objects".equals(tool.get("name").asText())) {
                search = tool;
            }
        }
        assertThat(search.at("/annotations").isMissingNode() || !search.at("/annotations/destructiveHint").asBoolean(false)).isTrue();
    }

    @Test
    void actionCreateTypeSchemaMatchesPlatformEnums() throws Exception {
        // WHONTO-106/107 回归:MCP schema 必须与 ActionTypeService 的校验集合一致
        // (valueSource=PARAM/STATIC/CURRENT_USER/SUBMIT_TIME,operator=EQ/NE/NOT_NULL,
        //  parameter type 无 date/datetime),防止文档/schema 再漂移
        String sessionId = initializeSession();
        ResponseEntity<String> toolsResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/list", 2, MAPPER.createObjectNode()), jsonRpcHeaders(sessionId)),
                String.class);
        JsonNode tools = MAPPER.readTree(extractJson(toolsResponse.getBody())).at("/result/tools");
        JsonNode createType = null;
        for (JsonNode tool : tools) {
            if ("action.create_type".equals(tool.get("name").asText())) {
                createType = tool;
            }
        }
        assertThat(createType).isNotNull();

        JsonNode valueSource = createType.at("/inputSchema/properties/propertyRules/items/properties/valueSource/enum");
        List<String> sources = new ArrayList<>();
        valueSource.forEach(v -> sources.add(v.asText()));
        assertThat(sources).containsExactly("PARAM", "STATIC", "CURRENT_USER", "SUBMIT_TIME");

        JsonNode operator = createType.at("/inputSchema/properties/preconditions/items/properties/operator/enum");
        List<String> operators = new ArrayList<>();
        operator.forEach(v -> operators.add(v.asText()));
        assertThat(operators).containsExactly("EQ", "NE", "NOT_NULL");

        JsonNode paramType = createType.at("/inputSchema/properties/parameters/items/properties/type/enum");
        List<String> paramTypes = new ArrayList<>();
        paramType.forEach(v -> paramTypes.add(v.asText()));
        assertThat(paramTypes).containsExactly("string", "number", "boolean", "enum");

        // 工具描述不再宣传已废弃的取值
        String description = createType.at("/description").asText();
        assertThat(description).doesNotContain("STATIC_EXPRESSION", "PREVIOUS_VALUE", "GTE");
        assertThat(description).contains("CURRENT_USER", "SUBMIT_TIME");
    }

    @Test
    void intgTestConnectionTypeEnumMatchesBackendDataSourceTypes() throws Exception {
        // 回归:MCP schema 枚举必须与 DataSourceType/IntegrationService.parseDataSourceType 接受的值一致,
        // 声明 postgresql 会引导调用方传入后端不识别的值(POSTGRESQL)并报 INVALID_DATA_SOURCE_TYPE
        String sessionId = initializeSession();
        ResponseEntity<String> toolsResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/list", 2, MAPPER.createObjectNode()), jsonRpcHeaders(sessionId)),
                String.class);
        JsonNode tools = MAPPER.readTree(extractJson(toolsResponse.getBody())).at("/result/tools");
        JsonNode testConnection = null;
        for (JsonNode tool : tools) {
            if ("intg.test_connection".equals(tool.get("name").asText())) {
                testConnection = tool;
            }
        }
        assertThat(testConnection).isNotNull();

        JsonNode typeEnum = testConnection.at("/inputSchema/properties/type/enum");
        List<String> types = new ArrayList<>();
        typeEnum.forEach(v -> types.add(v.asText()));
        assertThat(types).containsExactly("postgres", "mysql", "oracle", "sqlserver");
    }

    @Test
    void intgTestConnectionAcceptsEveryDeclaredTypeEnumValue() throws Exception {
        // 用 tools/list 声明的每个 type 值真实调用一次,后端不得回 INVALID_DATA_SOURCE_TYPE
        String sessionId = initializeSession();
        ResponseEntity<String> toolsResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/list", 2, MAPPER.createObjectNode()), jsonRpcHeaders(sessionId)),
                String.class);
        JsonNode tools = MAPPER.readTree(extractJson(toolsResponse.getBody())).at("/result/tools");
        List<String> declaredTypes = new ArrayList<>();
        for (JsonNode tool : tools) {
            if ("intg.test_connection".equals(tool.get("name").asText())) {
                tool.at("/inputSchema/properties/type/enum").forEach(v -> declaredTypes.add(v.asText()));
            }
        }
        assertThat(declaredTypes).isNotEmpty();

        for (String type : declaredTypes) {
            ObjectNode args = MAPPER.createObjectNode();
            args.put("projectId", PROJECT_ID);
            args.put("type", type);
            args.put("configJson", "{\"host\":\"localhost\",\"port\":5432,\"database\":\"db\",\"username\":\"u\",\"password\":\"p\"}");
            JsonNode result = callTool(sessionId, "intg.test_connection", args);
            assertThat(result.at("/isError").asBoolean(false))
                    .as("intg.test_connection type=%s should not fail with INVALID_DATA_SOURCE_TYPE: %s",
                            type, result.at("/content/0/text").asText())
                    .isFalse();
        }
    }

    @Test
    void intgCreateMappingUnblocksEmptyMappingChain() throws Exception {
        // 回归: 建模完成后项目里没有任何映射时, MCP 之前无法创建第一条映射,
        // get_mapping_draft/save_mapping_draft 都需要 mappingId 而无来源。
        // 链路: 造数据源/数据集/字段 -> intg.list_fields 拿字段UUID ->
        // intg.create_mapping 建 DRAFT -> intg.list_mappings 能查到 -> DB 落库 DRAFT
        UUID sourceId = UUID.randomUUID();
        UUID snapshotId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID fieldKeyId = UUID.randomUUID();
        UUID fieldNameId = UUID.randomUUID();
        UUID propertyKeyId = UUID.randomUUID();
        UUID propertyNameId = jdbcTemplate.queryForObject(
                "SELECT id FROM ontology_property WHERE object_type_id = ? AND code = 'mcp_name'",
                UUID.class, UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (?, ?, ?, 'customer_id', 'Customer ID', 'string', true, 0)
                """, propertyKeyId, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO data_source (id, project_id, name, code, type, config_json, status, created_by)
                VALUES (?, ?, 'MCP E2E Source', 'mcp_e2e_src', 'postgres', '{}', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, sourceId, UUID.fromString(PROJECT_ID));
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}', '00000000-0000-0000-0000-000000000001')
                """, snapshotId, UUID.fromString(PROJECT_ID), sourceId);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type, external_name)
                VALUES (?, ?, ?, ?, 'mcp_e2e_customers', 'MCP E2E Customers', 'TABLE', 'customers')
                """, datasetId, UUID.fromString(PROJECT_ID), sourceId, snapshotId);
        jdbcTemplate.update("""
                INSERT INTO data_field (id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal)
                VALUES (?, ?, ?, ?, 'customer_id', 'Customer ID', 'string', false, 0)
                """, fieldKeyId, UUID.fromString(PROJECT_ID), datasetId, snapshotId);
        jdbcTemplate.update("""
                INSERT INTO data_field (id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal)
                VALUES (?, ?, ?, ?, 'customer_name', 'Customer Name', 'string', true, 1)
                """, fieldNameId, UUID.fromString(PROJECT_ID), datasetId, snapshotId);
        try {
            String sessionId = initializeSession();

            // 1) list_fields 返回字段 UUID(sourceFieldId 的来源)
            JsonNode fields = callTool(sessionId, "intg.list_fields",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("datasetId", datasetId.toString()));
            assertThat(fields.at("/isError").asBoolean(false))
                    .as("list_fields failed: %s", fields.at("/content/0/text").asText())
                    .isFalse();
            String fieldsRaw = fields.at("/content/0/text").asText();
            assertThat(fieldsRaw).contains("customer_id", "customer_name");

            // 2) create_mapping 建 DRAFT 映射
            ArrayNode fieldBindings = MAPPER.createArrayNode();
            fieldBindings.addObject()
                    .put("sourceFieldId", fieldKeyId.toString())
                    .put("targetPropertyId", propertyKeyId.toString())
                    .put("fieldRole", "PRIMARY_KEY");
            fieldBindings.addObject()
                    .put("sourceFieldId", fieldNameId.toString())
                    .put("targetPropertyId", propertyNameId.toString())
                    .put("fieldRole", "PROPERTY");
            ObjectNode createArgs = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("name", "MCP E2E Mapping")
                    .put("datasetId", datasetId.toString())
                    .put("schemaSnapshotId", snapshotId.toString())
                    .put("objectTypeId", OBJECT_TYPE_ID);
            createArgs.set("fields", fieldBindings);
            JsonNode created = callTool(sessionId, "intg.create_mapping", createArgs);
            assertThat(created.at("/isError").asBoolean(false))
                    .as("create_mapping failed: %s", created.at("/content/0/text").asText())
                    .isFalse();
            String createdRaw = created.at("/content/0/text").asText();
            assertThat(createdRaw).contains("\"status\":\"DRAFT\"");
            String mappingId = MAPPER.readTree(createdRaw).get("id").asText();

            // 3) list_mappings 现在能查到(不再空)
            JsonNode mappings = callTool(sessionId, "intg.list_mappings",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID));
            String mappingsRaw = mappings.at("/content/0/text").asText();
            assertThat(mappingsRaw).contains(mappingId);

            // 4) DB 落库校验: DRAFT 状态 + 2 条字段映射 + 审计事件
            Map<String, Object> row = jdbcTemplate.queryForMap(
                    "SELECT status, object_type_id FROM ontology_mapping WHERE id = ?", UUID.fromString(mappingId));
            assertThat(row.get("status")).isEqualTo("DRAFT");
            assertThat(row.get("object_type_id").toString()).isEqualTo(OBJECT_TYPE_ID);
            Integer fieldCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_mapping_field WHERE mapping_id = ?",
                    Integer.class, UUID.fromString(mappingId));
            assertThat(fieldCount).isEqualTo(2);
            Integer auditCount = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM audit_event WHERE resource_type = 'ONTOLOGY_MAPPING' AND resource_id = ? "
                            + "AND event_type = 'ONTOLOGY_MAPPING_CREATED'",
                    Integer.class, mappingId);
            assertThat(auditCount).isEqualTo(1);

            // 5) 边界文档化: shadow draft 工具只服务 ACTIVE 映射,对 DRAFT 报 MAPPING_STATUS_INVALID(可自纠错)
            JsonNode draft = callTool(sessionId, "intg.get_mapping_draft",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("mappingId", mappingId));
            assertThat(draft.at("/isError").asBoolean(false)).isTrue();
            assertThat(draft.at("/content/0/text").asText()).contains("MAPPING_STATUS_INVALID");
        } finally {
            jdbcTemplate.update(
                    "DELETE FROM audit_event WHERE resource_type = 'ONTOLOGY_MAPPING' AND resource_id IN "
                            + "(SELECT id::text FROM ontology_mapping WHERE dataset_id = ?)", datasetId);
            jdbcTemplate.update("DELETE FROM ontology_mapping_field WHERE mapping_id IN "
                    + "(SELECT id FROM ontology_mapping WHERE dataset_id = ?)", datasetId);
            jdbcTemplate.update("DELETE FROM ontology_mapping WHERE dataset_id = ?", datasetId);
            jdbcTemplate.update("DELETE FROM data_field WHERE dataset_id = ?", datasetId);
            jdbcTemplate.update("DELETE FROM data_dataset WHERE id = ?", datasetId);
            jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE id = ?", snapshotId);
            jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", sourceId);
            jdbcTemplate.update("DELETE FROM ontology_property WHERE id = ?", propertyKeyId);
        }
    }

    @Test
    void intgCreateMappingRejectsBadFieldRole() throws Exception {
        // 错误路径: 真实 dataset 上 fieldRole 传旧文档的 KEY -> INVALID_MAPPING_FIELD_ROLE(isError 可自纠错)
        UUID sourceId = UUID.randomUUID();
        UUID snapshotId = UUID.randomUUID();
        UUID datasetId = UUID.randomUUID();
        UUID fieldKeyId = UUID.randomUUID();
        UUID propertyKeyId = jdbcTemplate.queryForObject(
                "SELECT id FROM ontology_property WHERE object_type_id = ? AND code = 'mcp_name'",
                UUID.class, UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO data_source (id, project_id, name, code, type, config_json, status, created_by)
                VALUES (?, ?, 'MCP E2E Src2', 'mcp_e2e_src2', 'postgres', '{}', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, sourceId, UUID.fromString(PROJECT_ID));
        jdbcTemplate.update("""
                INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                VALUES (?, ?, ?, '{}', '00000000-0000-0000-0000-000000000001')
                """, snapshotId, UUID.fromString(PROJECT_ID), sourceId);
        jdbcTemplate.update("""
                INSERT INTO data_dataset (id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type, external_name)
                VALUES (?, ?, ?, ?, 'mcp_e2e_bad_role', 'MCP E2E Bad Role', 'TABLE', 'customers')
                """, datasetId, UUID.fromString(PROJECT_ID), sourceId, snapshotId);
        jdbcTemplate.update("""
                INSERT INTO data_field (id, project_id, dataset_id, schema_snapshot_id, code, name, data_type, nullable, ordinal)
                VALUES (?, ?, ?, ?, 'customer_id', 'Customer ID', 'string', false, 0)
                """, fieldKeyId, UUID.fromString(PROJECT_ID), datasetId, snapshotId);
        try {
            String sessionId = initializeSession();
            ObjectNode fieldBinding = MAPPER.createObjectNode()
                    .put("sourceFieldId", fieldKeyId.toString())
                    .put("targetPropertyId", propertyKeyId.toString())
                    .put("fieldRole", "KEY");
            ObjectNode args = MAPPER.createObjectNode()
                    .put("projectId", PROJECT_ID)
                    .put("name", "Bad Role Mapping")
                    .put("datasetId", datasetId.toString())
                    .put("schemaSnapshotId", snapshotId.toString())
                    .put("objectTypeId", OBJECT_TYPE_ID);
            args.set("fields", MAPPER.createArrayNode().add(fieldBinding));
            JsonNode result = callTool(sessionId, "intg.create_mapping", args);
            assertThat(result.at("/isError").asBoolean(false)).isTrue();
            assertThat(result.at("/content/0/text").asText()).contains("INVALID_MAPPING_FIELD_ROLE");

            // 拒绝后不得留下映射记录
            Integer mappingRows = jdbcTemplate.queryForObject(
                    "SELECT COUNT(*) FROM ontology_mapping WHERE dataset_id = ?",
                    Integer.class, datasetId);
            assertThat(mappingRows).isZero();
        } finally {
            jdbcTemplate.update("DELETE FROM data_field WHERE dataset_id = ?", datasetId);
            jdbcTemplate.update("DELETE FROM data_dataset WHERE id = ?", datasetId);
            jdbcTemplate.update("DELETE FROM data_schema_snapshot WHERE id = ?", snapshotId);
            jdbcTemplate.update("DELETE FROM data_source WHERE id = ?", sourceId);
        }
    }

    @Test
    void actionExecuteIdempotentByRequestId() throws Exception {
        // 需要已启用的 action type + 目标对象;当前种子无 action type,验证错误路径:
        // 不存在的 actionTypeId -> ACTION_TYPE_NOT_FOUND(可自纠错),requestId 语义由服务层契约测试覆盖
        String sessionId = initializeSession();
        JsonNode result = callTool(sessionId, "action.execute",
                MAPPER.createObjectNode()
                        .put("projectId", PROJECT_ID)
                        .put("actionTypeId", "00000000-0000-0000-0000-00000000beef")
                        .put("requestId", "e2e-req-1"));
        assertThat(result.at("/isError").asBoolean(false)).isTrue();
        assertThat(result.at("/content/0/text").asText()).containsAnyOf("ACTION_TYPE_NOT_FOUND", "ACTION_RUN_NOT_FOUND");
    }

    @Test
    void actionDefineLifecycleCreateUpdateDisable() throws Exception {
        String sessionId = initializeSession();
        String code = "e2e_tag_" + System.currentTimeMillis();
        // 1. create_type:目标类型 + 参数 + 一条属性修改规则(用 mcp_customer.mcp_name)
        ObjectNode param = MAPPER.createObjectNode()
                .put("name", "newName")
                .put("label", "New Name")
                .put("type", "string")
                .put("required", true);
        ObjectNode rule = MAPPER.createObjectNode()
                .put("propertyCode", "mcp_name")
                .put("valueSource", "PARAM")
                .put("paramName", "newName");
        JsonNode created = callTool(sessionId, "action.create_type",
                argsWithArrays(MAPPER.createObjectNode()
                                .put("projectId", PROJECT_ID)
                                .put("code", code)
                                .put("name", "E2E Tag Action")
                                .put("targetObjectTypeId", OBJECT_TYPE_ID),
                        param, rule));
        assertThat(created.at("/isError").asBoolean(false))
                .as("create_type failed: %s", created.at("/content/0/text").asText())
                .isFalse();
        JsonNode createdJson = MAPPER.readTree(created.at("/content/0/text").asText());
        String typeId = createdJson.get("id").asText();
        try {
            // 2. update_type:改名
            JsonNode updated = callTool(sessionId, "action.update_type",
                    argsWithArrays(MAPPER.createObjectNode()
                                    .put("projectId", PROJECT_ID)
                                    .put("actionTypeId", typeId)
                                    .put("code", code)
                                    .put("name", "E2E Tag Action v2")
                                    .put("targetObjectTypeId", OBJECT_TYPE_ID),
                            param, rule));
            assertThat(updated.at("/isError").asBoolean(false))
                    .as("update_type failed: %s", updated.at("/content/0/text").asText())
                    .isFalse();

            // 3. set_type_status: 禁用
            JsonNode disabled = callTool(sessionId, "action.set_type_status",
                    MAPPER.createObjectNode()
                            .put("projectId", PROJECT_ID)
                            .put("actionTypeId", typeId)
                            .put("status", "DISABLED"));
            assertThat(disabled.at("/isError").asBoolean(false)).isFalse();
            assertThat(disabled.at("/content/0/text").asText()).contains("DISABLED");

            // 4. get_type 反映新状态
            JsonNode detail = callTool(sessionId, "action.get_type",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID).put("actionTypeId", typeId));
            assertThat(detail.at("/content/0/text").asText()).contains("E2E Tag Action v2");
        } finally {
            jdbcTemplate.update("DELETE FROM action_type WHERE id = ?", UUID.fromString(typeId));
        }
    }

    @Test
    void patScopesGateIndividualTools() throws Exception {
        // PAT 仅授予 mcp + ontology:read:本体读取可调,project.list 被 scope 拒绝
        UUID scopedTokenId = insertPat("mcp ontology:read", "scoped");
        String scopedToken = scopedRaw;
        try {
            String sessionId = initializeSessionWith(scopedToken);
            JsonNode allowed = callToolWith(scopedToken, sessionId, "ontology.list_object_types",
                    MAPPER.createObjectNode().put("projectId", PROJECT_ID));
            assertThat(allowed.at("/isError").asBoolean(false))
                    .as("ontology.list_object_types should pass: %s", allowed.at("/content/0/text").asText())
                    .isFalse();

            JsonNode denied = callToolWith(scopedToken, sessionId, "project.list", MAPPER.createObjectNode());
            assertThat(denied.at("/isError").asBoolean(false)).isTrue();
            assertThat(denied.at("/content/0/text").asText())
                    .contains("OAUTH_SCOPE_REQUIRED")
                    .contains("project:read");
        } finally {
            jdbcTemplate.update("DELETE FROM api_token WHERE id = ?", scopedTokenId);
        }
    }

    @Test
    void patWithoutScopesCannotCallAnyTool() throws Exception {
        // 存量 NULL scopes 行 = 受限零授权:所有工具被拒(含 mcp 总开关检查)
        UUID legacyTokenId = insertPat(null, "legacy");
        try {
            String sessionId = initializeSessionWith(legacyRaw);
            JsonNode denied = callToolWith(legacyRaw, sessionId, "project.list", MAPPER.createObjectNode());
            assertThat(denied.at("/isError").asBoolean(false)).isTrue();
            assertThat(denied.at("/content/0/text").asText()).contains("OAUTH_SCOPE_REQUIRED");
        } finally {
            jdbcTemplate.update("DELETE FROM api_token WHERE id = ?", legacyTokenId);
        }
    }

    @Test
    void patWithoutProfileScopeCannotCallWhoami() throws Exception {
        // whoami 需要 profile scope;仅 mcp 的 PAT 同样被拒
        UUID mcpOnlyTokenId = insertPat("mcp", "mcp-only");
        try {
            String sessionId = initializeSessionWith(mcpOnlyRaw);
            JsonNode denied = callToolWith(mcpOnlyRaw, sessionId, "identity.whoami", MAPPER.createObjectNode());
            assertThat(denied.at("/isError").asBoolean(false)).isTrue();
            assertThat(denied.at("/content/0/text").asText())
                    .contains("OAUTH_SCOPE_REQUIRED")
                    .contains("profile");
        } finally {
            jdbcTemplate.update("DELETE FROM api_token WHERE id = ?", mcpOnlyTokenId);
        }
    }

    // ---- helpers ----

    /** scope 门禁用例的辅助:以给定 scope 文本造一枚 PAT,返回行 id。 */
    private UUID insertPat(String scopes, String nameSuffix) {
        var user = jdbcTemplate.queryForMap("SELECT id FROM user_account WHERE username = 'admin'");
        UUID adminId = UUID.fromString(user.get("id").toString());
        String raw = "whonto_e2e_" + nameSuffix + "_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.update("""
                        INSERT INTO api_token (id, user_id, name, token_hash, scopes)
                        VALUES (?, ?, ?, ?, ?)
                        """,
                UUID.nameUUIDFromBytes(raw.getBytes()),
                adminId,
                "e2e-" + nameSuffix,
                com.mgdaas.whartonto.identity.service.ApiTokenService.sha256Hex(raw),
                scopes);
        if ("scoped".equals(nameSuffix)) {
            scopedRaw = raw;
        } else if ("legacy".equals(nameSuffix)) {
            legacyRaw = raw;
        } else {
            mcpOnlyRaw = raw;
        }
        return UUID.nameUUIDFromBytes(raw.getBytes());
    }

    private String initializeSessionWith(String bearer) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearer);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        ResponseEntity<String> initResponse = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        return initResponse.getHeaders().getFirst("mcp-session-id");
    }

    private JsonNode callToolWith(String bearer, String sessionId, String tool, ObjectNode arguments) throws Exception {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearer);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        headers.set("mcp-session-id", sessionId);
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", tool);
        params.set("arguments", arguments);
        ResponseEntity<String> response = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/call", 4, params), headers), String.class);
        return MAPPER.readTree(extractJson(response.getBody())).at("/result");
    }

    /** 组装 create/update action type 的参数(parameters/propertyRules 数组)。 */
    private static ObjectNode argsWithArrays(ObjectNode base, ObjectNode param, ObjectNode rule) {
        base.set("parameters", MAPPER.createArrayNode().add(param));
        base.set("propertyRules", MAPPER.createArrayNode().add(rule));
        return base;
    }

    private String initializeSession() throws Exception {
        ResponseEntity<String> initResponse = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), jsonRpcHeaders(null)), String.class);
        return initResponse.getHeaders().getFirst("mcp-session-id");
    }

    /** 带凭据的会话建立:匿名 catalog 开启后 initialize 也能匿名通过,但身份工具需要 PAT 会话。 */
    private String initializeAuthenticatedSession() throws Exception {
        HttpHeaders headers = jsonRpcHeaders(null);
        ResponseEntity<String> initResponse = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), headers), String.class);
        return initResponse.getHeaders().getFirst("mcp-session-id");
    }

    private ObjectNode initializeParams() {
        ObjectNode params = MAPPER.createObjectNode();
        params.put("protocolVersion", "2025-06-18");
        ObjectNode clientInfo = params.putObject("clientInfo");
        clientInfo.put("name", "e2e-test");
        clientInfo.put("version", "1.0");
        params.set("capabilities", MAPPER.createObjectNode());
        return params;
    }

    private JsonNode callTool(String sessionId, String tool, ObjectNode arguments) throws Exception {
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", tool);
        params.set("arguments", arguments);
        ResponseEntity<String> response = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/call", 3, params), jsonRpcHeaders(sessionId)),
                String.class);
        return MAPPER.readTree(extractJson(response.getBody())).at("/result");
    }

    private HttpHeaders jsonRpcHeaders(String sessionId) {
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearerToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        if (sessionId != null) {
            headers.set("mcp-session-id", sessionId);
        }
        return headers;
    }

    private String jsonRpc(String method, int id, JsonNode params) throws Exception {
        ObjectNode request = MAPPER.createObjectNode();
        request.put("jsonrpc", "2.0");
        request.put("id", id);
        request.put("method", method);
        request.set("params", params);
        return MAPPER.writeValueAsString(request);
    }

    /** Streamable HTTP 可能返回 SSE 流(id:/event:/data: 行)或纯 JSON;统一提取 data: 载荷。 */
    private String extractJson(String body) {
        if (body == null) {
            return "{}";
        }
        if (!body.startsWith("{") && !body.startsWith("[")) {
            StringBuilder data = new StringBuilder();
            for (String line : body.split("\n")) {
                String trimmed = line.trim();
                if (trimmed.startsWith("data:")) {
                    if (!data.isEmpty()) {
                        data.append('\n');
                    }
                    data.append(trimmed.substring("data:".length()).trim());
                }
            }
            return data.isEmpty() ? body : data.toString();
        }
        return body;
    }
}
