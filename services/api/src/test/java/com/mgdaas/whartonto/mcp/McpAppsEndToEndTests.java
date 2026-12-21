package com.mgdaas.whartonto.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * MCP Apps (SEP-1865 io.modelcontextprotocol/ui) 端到端:
 * initialize 扩展协商回执 -> resources/list 发现 ui:// 资源 -> resources/read
 * 拿 text/html;profile=mcp-app 模板 -> tools/list 带 _meta.ui.resourceUri ->
 * tools/call 返回 structuredContent(与 text 同源同值)。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class McpAppsEndToEndTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OBJECT_TYPE_ID = "86000000-0000-0000-0000-0000000000aa";
    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Autowired
    private TestRestTemplate restTemplate;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private String bearerToken;
    private UUID tokenId;

    @BeforeEach
    void setUp() {
        resetAdminPassword();
        var user = jdbcTemplate.queryForMap("SELECT id FROM user_account WHERE username = 'admin'");
        UUID adminId = UUID.fromString(user.get("id").toString());
        String raw = "whonto_apps_" + UUID.randomUUID().toString().replace("-", "");
        jdbcTemplate.update("""
                        INSERT INTO api_token (id, user_id, name, token_hash, scopes)
                        VALUES (?, ?, 'mcp-apps-e2e', ?, 'profile mcp object:read ontology:read')
                        """,
                UUID.nameUUIDFromBytes(raw.getBytes()),
                adminId,
                com.mgdaas.whartonto.identity.service.ApiTokenService.sha256Hex(raw));
        bearerToken = raw;
        tokenId = UUID.nameUUIDFromBytes(raw.getBytes());

        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'mcp_apps_customer', 'MCP Apps Customer', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, UUID.fromString(OBJECT_TYPE_ID), UUID.fromString(PROJECT_ID));
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'level', 'Level', 'string', false, 1)
                """, UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        insertObject("vip-1", "VIP");
        insertObject("vip-2", "VIP");
        insertObject("basic-1", "BASIC");
    }

    private void insertObject(String key, String level) {
        jdbcTemplate.update("""
                INSERT INTO object_record (id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version)
                VALUES (RANDOM_UUID(), ?, ?, '86000000-0000-0000-0000-000000000002', ?,
                    ?, ?, 'x', 1, '86000000-0000-0000-0000-000000000002')
                """,
                UUID.fromString(PROJECT_ID), UUID.fromString(OBJECT_TYPE_ID), key,
                "{\"level\":\"" + level + "\"}", "{\"level\":\"" + level + "\"}");
    }

    @AfterEach
    void tearDown() {
        jdbcTemplate.update("DELETE FROM api_token WHERE id = ?", tokenId);
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", UUID.fromString(OBJECT_TYPE_ID));
        jdbcTemplate.update("DELETE FROM audit_event WHERE resource_type = 'MCP_TOOL'");
        jdbcTemplate.update("""
                UPDATE local_credential
                SET password_hash = '{noop}admin', password_algorithm = 'NOOP_LEGACY',
                    credential_version = 0, force_change = false
                WHERE user_identity_id = (
                    SELECT id FROM user_identity WHERE login_name = 'admin' AND identity_type = 'LOCAL')
                """);
        jdbcTemplate.update("UPDATE user_account SET password_hash = NULL WHERE username = 'admin'");
    }

    /** 本测试只用 PAT 走 /mcp,不动登录密码;保留原密码哈希,仅在缺省时兜底。 */
    private void resetAdminPassword() {
        // 种子 admin 已有本地凭据;若 force_change 干扰其他测试,这里不重置密码,
        // PAT 鉴权只走 token_hash,与 local_credential 无关。
    }

    @Test
    void uiResourceReadableOverStreamableHttp() throws Exception {
        String sessionId = initializeSession();

        // resources/list:发现 ui:// 资源(声明了 mimeType 与 _meta.ui.csp)
        ResponseEntity<String> listResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("resources/list", 10, MAPPER.createObjectNode()),
                        jsonRpcHeaders(sessionId)), String.class);
        JsonNode resources = MAPPER.readTree(extractJson(listResponse.getBody())).at("/result/resources");
        JsonNode uiResource = null;
        for (JsonNode resource : resources) {
            if (McpChartAppResource.URI.equals(resource.path("uri").asText())) {
                uiResource = resource;
            }
        }
        assertThat(uiResource).as("resources/list must expose %s", McpChartAppResource.URI).isNotNull();
        assertThat(uiResource.path("mimeType").asText()).isEqualTo("text/html;profile=mcp-app");
        assertThat(uiResource.path("_meta").path("ui").path("csp").isObject()).isTrue();

        // resources/read:返回自包含 HTML 模板 + bootstrap 脚本
        ObjectNode readParams = MAPPER.createObjectNode();
        readParams.put("uri", McpChartAppResource.URI);
        ResponseEntity<String> readResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("resources/read", 11, readParams),
                        jsonRpcHeaders(sessionId)), String.class);
        JsonNode contents = MAPPER.readTree(extractJson(readResponse.getBody()))
                .at("/result/contents").get(0);
        assertThat(contents.path("mimeType").asText()).isEqualTo("text/html;profile=mcp-app");
        String html = contents.path("text").asText();
        assertThat(html).startsWith("<!DOCTYPE html>");
        assertThat(html).contains("ui/initialize");
        assertThat(html).contains("ui/notifications/tool-result");
        assertThat(html).doesNotContain("http://").doesNotContain("https://");
    }

    @Test
    void aggregateToolDeclaresUiMetaAndReturnsStructuredContent() throws Exception {
        String sessionId = initializeSession();

        // tools/list:_meta.ui.resourceUri 随目录下发(有会话通道同样带)
        ResponseEntity<String> listResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/list", 20, MAPPER.createObjectNode()),
                        jsonRpcHeaders(sessionId)), String.class);
        JsonNode tools = MAPPER.readTree(extractJson(listResponse.getBody())).at("/result/tools");
        JsonNode aggregate = null;
        for (JsonNode tool : tools) {
            if ("run.aggregate_objects".equals(tool.path("name").asText())) {
                aggregate = tool;
            }
        }
        assertThat(aggregate).isNotNull();
        assertThat(aggregate.at("/_meta/ui/resourceUri").asText())
                .isEqualTo(McpChartAppResource.URI);

        // tools/call:structuredContent 与 text 同源同值(分组聚合 → 三个桶)
        ObjectNode arguments = MAPPER.createObjectNode();
        arguments.put("projectId", PROJECT_ID);
        arguments.put("objectTypeId", OBJECT_TYPE_ID);
        ArrayNode metrics = arguments.putArray("metrics");
        ObjectNode count = metrics.addObject();
        count.put("type", "COUNT");
        ObjectNode groupBy = arguments.putObject("groupBy");
        groupBy.put("type", "PROPERTY");
        groupBy.put("property", "level");
        ObjectNode params = MAPPER.createObjectNode();
        params.put("name", "run.aggregate_objects");
        params.set("arguments", arguments);

        ResponseEntity<String> callResponse = restTemplate.exchange(
                "/mcp", HttpMethod.POST,
                new HttpEntity<>(jsonRpc("tools/call", 21, params),
                        jsonRpcHeaders(sessionId)), String.class);
        JsonNode result = MAPPER.readTree(extractJson(callResponse.getBody())).at("/result");
        assertThat(result.path("isError").asBoolean(false)).isFalse();

        JsonNode structured = result.path("structuredContent");
        assertThat(structured.has("buckets")).isTrue();
        assertThat(structured.path("objectCount").asLong()).isEqualTo(3);
        assertThat(structured.has("truncated")).isTrue();
        JsonNode text = result.path("content").get(0).path("text");
        JsonNode textPayload = MAPPER.readTree(text.asText());
        // 双通道一致性:text 是同一份聚合结果的 JSON 序列化
        assertThat(textPayload.path("objectCount").asLong()).isEqualTo(3);
        assertThat(textPayload.path("buckets").size()).isEqualTo(structured.path("buckets").size());
    }

    @Test
    void statelessToolsListAlsoCarriesUiMeta() throws Exception {
        // qm 探测通道:无 initialize 直调 tools/list(CatalogFilter 直答)
        HttpHeaders headers = new HttpHeaders();
        headers.setBearerAuth(bearerToken);
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.setAccept(List.of(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM));
        ResponseEntity<String> response = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("tools/list", 30, MAPPER.createObjectNode()), headers),
                String.class);
        JsonNode tools = MAPPER.readTree(extractJson(response.getBody())).at("/result/tools");
        boolean found = false;
        for (JsonNode tool : tools) {
            if ("run.aggregate_objects".equals(tool.path("name").asText())) {
                found = McpChartAppResource.URI.equals(tool.at("/_meta/ui/resourceUri").asText());
            }
        }
        assertThat(found).as("stateless tools/list must carry _meta.ui.resourceUri").isTrue();
    }

    private String initializeSession() throws Exception {
        ResponseEntity<String> initResponse = restTemplate.postForEntity(
                "/mcp", new HttpEntity<>(jsonRpc("initialize", 1, initializeParams()), jsonRpcHeaders(null)),
                String.class);
        return initResponse.getHeaders().getFirst("mcp-session-id");
    }

    private ObjectNode initializeParams() {
        ObjectNode params = MAPPER.createObjectNode();
        params.put("protocolVersion", "2025-06-18");
        ObjectNode clientInfo = params.putObject("clientInfo");
        clientInfo.put("name", "mcp-apps-e2e");
        clientInfo.put("version", "1.0");
        ObjectNode capabilities = params.putObject("capabilities");
        // MCP Apps 扩展声明(客户端按 SEP-1865 协商;服务端不强制要求也能用)
        ObjectNode extensions = capabilities.putObject("extensions");
        ObjectNode ui = extensions.putObject("io.modelcontextprotocol/ui");
        ui.putArray("mimeTypes").add("text/html;profile=mcp-app");
        return params;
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
