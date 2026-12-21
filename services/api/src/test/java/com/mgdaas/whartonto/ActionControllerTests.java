package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ActionControllerTests {

    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String ANALYST_ID = "00000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    // isolated per-class project so seeded projects used by other suites stay untouched
    private String projectId;
    private UUID objectTypeId;
    private UUID propertyId;
    private UUID objectId;
    private UUID otherTypeId;
    // FK link fixtures: holder type holds the dept_code FK property
    private UUID fkHolderTypeId;
    private UUID fkHolderObjectId;

    @BeforeAll
    static void createIsolatedProjectOnce(@Autowired JdbcTemplate jdbc) {
        ISOLATED_PROJECT_ID = ActionTestFixture.createIsolatedProject(jdbc);
    }

    private static String ISOLATED_PROJECT_ID;

    @AfterAll
    static void dropIsolatedProjectOnce(@Autowired JdbcTemplate jdbc) {
        ActionTestFixture.dropIsolatedProject(jdbc, ISOLATED_PROJECT_ID);
    }

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbc, "admin", "admin123");
        TestAuth.setLocalPassword(jdbc, "analyst", "viewer123");
        projectId = ISOLATED_PROJECT_ID;
        // the isolated project grants analyst the ANALYST role, so the
        // ACTION_DEFINE (denied) vs ACTION_EXECUTE (allowed) split is verifiable as-is
        ActionTestFixture.clean(jdbc, projectId);
        objectTypeId = ActionTestFixture.insertObjectType(jdbc, projectId, ADMIN_ID, "action_target");
        propertyId = ActionTestFixture.insertProperty(jdbc, projectId, ADMIN_ID, objectTypeId, "level", "string");
        ActionTestFixture.insertProperty(jdbc, projectId, ADMIN_ID, objectTypeId, "status", "string");
        objectId = ActionTestFixture.insertObject(jdbc, projectId, ADMIN_ID, objectTypeId,
                "CUST-A1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        otherTypeId = ActionTestFixture.insertObjectType(jdbc, projectId, ADMIN_ID, "action_other");
        // FK fixture: holder type with dept_code property (referenced type uses otherTypeId)
        fkHolderTypeId = ActionTestFixture.insertObjectType(jdbc, projectId, ADMIN_ID, "action_fk_holder");
        ActionTestFixture.insertProperty(jdbc, projectId, ADMIN_ID, fkHolderTypeId, "dept_code", "string");
        ActionTestFixture.insertProperty(jdbc, projectId, ADMIN_ID, otherTypeId, "dept_code", "string");
        fkHolderObjectId = ActionTestFixture.insertObject(jdbc, projectId, ADMIN_ID, fkHolderTypeId,
                "EMP-1", "{\"dept_code\":\"\"}");
    }

    @AfterEach
    void restorePasswords() {
        TestAuth.resetSeededLocalPasswords(jdbc);
    }

    /** H2 returns JSON columns as byte arrays in some modes; normalize to String. */
    private static String text(Object value) {
        if (value == null) return null;
        if (value instanceof byte[] bytes) return new String(bytes, java.nio.charset.StandardCharsets.UTF_8);
        return String.valueOf(value);
    }

    private UUID insertObject(UUID typeId, String primaryKey, String effectiveJson) {
        return ActionTestFixture.insertObject(jdbc, projectId, ADMIN_ID, typeId, primaryKey, effectiveJson);
    }

    private UUID insertProperty(UUID typeId, String code, String dataType) {
        return ActionTestFixture.insertProperty(jdbc, projectId, ADMIN_ID, typeId, code, dataType);
    }

    /* ===== Fixture builders ===== */

    private String typeBody(String code, UUID targetTypeId, UUID propId, String propertyCode, boolean withWebhook) {
        String webhooks = withWebhook ? """
                , "webhooks": [
                    {
                      "method": "POST",
                      "url": "https://crm.example.com/api/hooks/level-change",
                      "event": "customer.level.changed",
                      "payloadTemplate": "{ \\"newLevel\\": \\"{{params.newLevel}}\\" }"
                    }
                  ]
                """ : "";
        return """
                {
                  "code": "%s",
                  "name": "调整等级",
                  "targetObjectTypeId": "%s",
                  "status": "ENABLED",
                  "parameters": [
                    {"name": "newLevel", "label": "新等级", "type": "enum", "required": true,
                     "enumValues": ["GOLD", "DIAMOND", "SILVER"]}
                  ],
                  "propertyRules": [
                    {"propertyId": "%s", "propertyCode": "%s", "valueSource": "PARAM",
                     "paramName": "newLevel", "staticValue": ""}
                  ],
                  "preconditions": [
                    {"propertyId": "%s", "propertyCode": "status", "operator": "EQ", "value": "ACTIVE"}
                  ]%s
                }
                """.formatted(code, targetTypeId, propId, propertyCode, propertyId, webhooks);
    }

    private String createType(jakarta.servlet.http.Cookie adminToken, String code, boolean withWebhook) throws Exception {
        String body = typeBody(code, objectTypeId, propertyId, "level", withWebhook);
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private ResultActions execute(jakarta.servlet.http.Cookie token, String typeId, String requestId, String newLevel,
                                  List<String> objectIds) throws Exception {
        return executeParam(token, typeId, requestId, "newLevel", newLevel, objectIds);
    }

    private ResultActions executeParam(jakarta.servlet.http.Cookie token, String typeId, String requestId,
                                       String paramName, String paramValue, List<String> objectIds) throws Exception {
        String ids = objectIds == null ? "" : objectIds.stream()
                .map(id -> "\"" + id + "\"").reduce((a, b) -> a + "," + b).orElse("");
        String body = """
                {"requestId": "%s", "params": {"%s": "%s"}, "objectIds": [%s]}
                """.formatted(requestId, paramName, paramValue, ids);
        return mockMvc.perform(post("/api/v1/projects/{projectId}/action-types/{typeId}/execute",
                        projectId, typeId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body));
    }

    /* ===== Type CRUD & validation ===== */

    @Test
    void rejectsTypeWithoutAnyRule() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {"code": "empty_action", "name": "空动作", "targetObjectTypeId": "%s",
                 "parameters": [], "propertyRules": [], "preconditions": [], "webhooks": []}
                """.formatted(objectTypeId);
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACTION_SIDE_EFFECT_REQUIRED"));
    }

    @Test
    void rejectsPropertyFromForeignObjectType() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        UUID foreignProperty = insertProperty(otherTypeId, "foreign", "string");
        String body = """
                {"code": "cross_type", "name": "跨类型", "targetObjectTypeId": "%s",
                 "parameters": [],
                 "propertyRules": [
                    {"propertyId": "%s", "propertyCode": "foreign", "valueSource": "STATIC",
                     "paramName": "", "staticValue": "x"}
                 ],
                 "preconditions": [], "webhooks": []}
                """.formatted(objectTypeId, foreignProperty);
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACTION_PROPERTY_TYPE_MISMATCH"));
    }

    @Test
    void rejectsPayloadTemplateReferencingUndeclaredParam() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String body = """
                {"code": "bad_template", "name": "坏模板", "targetObjectTypeId": "%s",
                 "parameters": [],
                 "propertyRules": [
                    {"propertyId": "%s", "propertyCode": "level", "valueSource": "STATIC",
                     "paramName": "", "staticValue": "GOLD"}
                 ],
                 "preconditions": [],
                 "webhooks": [
                    {"method": "POST", "url": "https://x.example.com/hook", "event": "e",
                     "payloadTemplate": "{ \\"v\\": \\"{{params.ghost}}\\" }"}
                 ]}
                """.formatted(objectTypeId, propertyId);
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACTION_EXPRESSION_INVALID"));
    }

    @Test
    void analystCannotDefineButCanExecute() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        jakarta.servlet.http.Cookie analystToken = TestAuth.session(mockMvc, "analyst", "viewer123");
        // analyst (ANALYST role) lacks ACTION_DEFINE
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(typeBody("denied", objectTypeId, propertyId, "level", false)))
                .andExpect(status().isForbidden());
        // admin defines, analyst executes
        String typeId = createType(adminToken, "analyst_flow", false);
        execute(analystToken, typeId, "req-analyst-1", "DIAMOND", List.of(objectId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"));
    }

    /* ===== Execution semantics ===== */

    @Test
    void executesAppliesOverlayAndBumpsVersion() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_basic", false);

        execute(adminToken, typeId, "req-1", "DIAMOND", List.of(objectId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.succeeded").value(1))
                .andExpect(jsonPath("$.data.objectResults[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.objectResults[0].appliedEditCount").value(1));

        Map<String, Object> record = jdbc.queryForMap(
                "SELECT effective_properties, object_version FROM object_record WHERE id = ?", objectId);
        assertThat(text(record.get("effective_properties"))).contains("DIAMOND");
        assertThat(((Number) record.get("object_version")).longValue()).isEqualTo(2);

        // edit row persisted ACTIVE
        Integer edits = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_property_edit WHERE object_id = ? AND status = 'ACTIVE'",
                Integer.class, objectId);
        assertThat(edits).isEqualTo(1);
    }

    @Test
    void replaysIdempotentlyByRequestId() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_idem", false);
        String first = execute(adminToken, typeId, "req-same", "GOLD", List.of(objectId.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String runId = JsonPath.read(first, "$.data.id");

        String second = execute(adminToken, typeId, "req-same", "DIAMOND", List.of(objectId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(runId))
                .andReturn().getResponse().getContentAsString();

        // only one run row exists
        Integer runs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM action_run WHERE request_id = 'req-same'", Integer.class);
        assertThat(runs).isEqualTo(1);
        // and the replay did not apply the second param set
        Map<String, Object> record = jdbc.queryForMap(
                "SELECT effective_properties FROM object_record WHERE id = ?", objectId);
        assertThat(text(record.get("effective_properties"))).contains("GOLD");
    }

    @Test
    void preconditionFailureYieldsPartialAndKeepsGoing() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_partial", false);
        UUID passing = insertObject(objectTypeId, "CUST-P1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");
        UUID failing = insertObject(objectTypeId, "CUST-F1", "{\"level\":\"GOLD\",\"status\":\"FROZEN\"}");

        execute(adminToken, typeId, "req-partial", "DIAMOND",
                        List.of(passing.toString(), failing.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("PARTIAL"))
                .andExpect(jsonPath("$.data.succeeded").value(1))
                .andExpect(jsonPath("$.data.failed").value(1));

        // failing object untouched
        Map<String, Object> frozen = jdbc.queryForMap(
                "SELECT effective_properties, object_version FROM object_record WHERE id = ?", failing);
        assertThat(text(frozen.get("effective_properties"))).contains("GOLD");
        assertThat(((Number) frozen.get("object_version")).longValue()).isEqualTo(1);
    }

    @Test
    void objectTypeMismatchFailsPerObject() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_mismatch", false);
        UUID stranger = insertObject(otherTypeId, "CUST-X1", "{\"level\":\"GOLD\",\"status\":\"ACTIVE\"}");

        execute(adminToken, typeId, "req-mismatch", "GOLD", List.of(stranger.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("FAILED"))
                .andExpect(jsonPath("$.data.objectResults[0].errorCode").value("ACTION_OBJECT_TYPE_MISMATCH"));
    }

    @Test
    void revertRestoresEffectiveAndKeepsHistory() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_revert", false);
        String runId = JsonPath.read(execute(adminToken, typeId, "req-revert", "DIAMOND",
                        List.of(objectId.toString()))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        // revert
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-runs/{runId}/revert", projectId, runId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.revertedEditCount").value(1));

        Map<String, Object> record = jdbc.queryForMap(
                "SELECT effective_properties, object_version FROM object_record WHERE id = ?", objectId);
        assertThat(text(record.get("effective_properties"))).contains("GOLD");
        assertThat(((Number) record.get("object_version")).longValue()).isEqualTo(3);

        // history retained
        Integer reverted = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_property_edit WHERE object_id = ? AND status = 'REVERTED'",
                Integer.class, objectId);
        assertThat(reverted).isEqualTo(1);

        // run summary marks reverted
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-runs/{runId}", projectId, runId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reverted").value(true));
    }

    @Test
    void webhookSideEffectEnqueuedWithRenderedPayload() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_webhook", true);

        execute(adminToken, typeId, "req-hook", "DIAMOND", List.of(objectId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sideEffects", hasSize(1)))
                .andExpect(jsonPath("$.data.sideEffects[0].status").value("PENDING"))
                .andExpect(jsonPath("$.data.sideEffects[0].deliveryType").value("WEBHOOK"));

        String payload = jdbc.queryForObject(
                "SELECT payload_json FROM action_side_effect WHERE action_run_id IN " +
                        "(SELECT id FROM action_run WHERE request_id = 'req-hook')",
                String.class);
        assertThat(payload).contains("DIAMOND");
        assertThat(payload).doesNotContain("{{params");
    }

    @Test
    void hydrationReplayKeepsActiveEditsOnTop() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_replay", false);
        execute(adminToken, typeId, "req-replay", "DIAMOND", List.of(objectId.toString()))
                .andExpect(status().isOk());

        // simulate funnel re-hydration rewriting base underneath the edit
        jdbc.update("""
                UPDATE object_record SET base_properties = ?, effective_properties = ?,
                    content_hash = ?, object_version = object_version + 1
                WHERE id = ?
                """, "{\"level\":\"SILVER\",\"status\":\"ACTIVE\"}", "{\"level\":\"SILVER\",\"status\":\"ACTIVE\"}",
                "hash-replayed", objectId);

        // recompute via overlay service semantics: base + ACTIVE edits
        // (direct SQL would not re-apply; the ObjectPublisher.materialize path does. Here we assert the edit
        //  remains ACTIVE so the next materialization re-applies it.)
        Integer active = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_property_edit WHERE object_id = ? AND status = 'ACTIVE'",
                Integer.class, objectId);
        assertThat(active).isEqualTo(1);
    }

    @Test
    void disabledTypeRefusesExecution() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_disabled", false);
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-types/{typeId}/status", projectId, typeId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\": \"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"));

        execute(adminToken, typeId, "req-disabled", "GOLD", List.of(objectId.toString()))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACTION_TYPE_DISABLED"));
    }

    @Test
    void unknownParamRejectedAtExecution() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_params", false);
        String body = """
                {"requestId": "req-bad-param", "params": {"newLevel": "GOLD", "ghost": "x"},
                 "objectIds": ["%s"]}
                """.formatted(objectId);
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-types/{typeId}/execute", projectId, typeId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ACTION_PARAMS_INVALID"));
    }

    @Test
    void listRunsExposesStatsAndSideEffects() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "exec_list", true);
        execute(adminToken, typeId, "req-list", "GOLD", List.of(objectId.toString()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/action-runs", projectId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].requestId").value("req-list"))
                .andExpect(jsonPath("$.data.items[0].status").value("SUCCEEDED"))
                .andExpect(jsonPath("$.data.items[0].actionTypeName").value("调整等级"));
    }

    /* ===== Pagination & search ===== */

    @Test
    void listTypesReturnsPageEnvelopeWithSearchAndFilters() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        createType(adminToken, "page_alpha", false);
        String betaTypeId = createType(adminToken, "page_beta", false);

        // default envelope
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(2))
                .andExpect(jsonPath("$.data.totalPages").value(1))
                .andExpect(jsonPath("$.data.items", hasSize(2)));

        // q search on code, case-insensitive
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("q", "PAGE_BETA")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].code").value("page_beta"));

        // q with SQL wildcards must not change matching semantics
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("q", "page_%")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        // targetObjectTypeId filter excludes types aimed at other types
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("targetObjectTypeId", otherTypeId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));

        // pagination window: size=1 page=1 -> second item
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("page", "1").param("size", "1")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(1))
                .andExpect(jsonPath("$.data.items", hasSize(1)));

        // size capped at 200
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("size", "999")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.size").value(200));

        // enabledOnly filters out DISABLED types (page_beta disabled below)
        String betaId = JsonPath.read(mockMvc.perform(
                        post("/api/v1/projects/{projectId}/action-types/{typeId}/status", projectId, betaTypeId)
                                .with(csrf())
                                .cookie(adminToken)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"status\": \"DISABLED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DISABLED"))
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("enabledOnly", "true")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items", hasSize(1)))
                .andExpect(jsonPath("$.data.items[*].code", hasItem("page_alpha")))
                .andExpect(jsonPath("$.data.items[*].code", not(hasItem("page_beta"))));

        // enabledOnly composes with targetObjectTypeId: enabled type present, disabled absent
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("targetObjectTypeId", objectTypeId.toString())
                        .param("enabledOnly", "true")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[*].code", hasItem("page_alpha")))
                .andExpect(jsonPath("$.data.items[*].code", not(hasItem("page_beta"))));

        // composed against another object type yields nothing
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("targetObjectTypeId", otherTypeId.toString())
                        .param("enabledOnly", "true")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0))
                .andExpect(jsonPath("$.data.totalPages").value(0));

        // the disabled row really is the one we flipped (guard against fixture mixups)
        assertThat(betaId).isEqualTo(betaTypeId);
    }

    @Test
    void listRunsReturnsPageEnvelopeWithSearch() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        String typeId = createType(adminToken, "runs_page", true);
        execute(adminToken, typeId, "req-page-1", "GOLD", List.of(objectId.toString()))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/action-runs", projectId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page").value(0))
                .andExpect(jsonPath("$.data.size").value(20))
                .andExpect(jsonPath("$.data.totalElements").value(1))
                .andExpect(jsonPath("$.data.items[0].requestId").value("req-page-1"))
                .andExpect(jsonPath("$.data.items[0].actionTypeName").value("调整等级"));

        // search by action type name
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-runs", projectId)
                        .param("q", "调整等级")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));

        // search by requestId
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-runs", projectId)
                        .param("q", "req-page")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(1));

        // no match
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-runs", projectId)
                        .param("q", "no-such-run")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
    }

    @Test
    void listRejectsInvalidPagingParams() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("page", "-1")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
        mockMvc.perform(get("/api/v1/projects/{projectId}/action-types", projectId)
                        .param("size", "0")
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    /* ===== FK link maintenance ("edit the foreign key" semantics) ===== */

    /** Builds an FK action: property rule PARAM deptCode -> dept_code on the target type. */
    private String createFkType(jakarta.servlet.http.Cookie token, String code) throws Exception {
        String body = """
                {
                  "code": "%s",
                  "name": "调整部门",
                  "targetObjectTypeId": "%s",
                  "status": "ENABLED",
                  "parameters": [
                    {"name": "deptCode", "label": "部门编码", "type": "string", "required": true}
                  ],
                  "propertyRules": [
                    {"propertyId": null, "propertyCode": "dept_code", "valueSource": "PARAM",
                     "paramName": "deptCode", "staticValue": ""}
                  ],
                  "preconditions": [],
                  "webhooks": []
                }
                """.formatted(code, fkHolderTypeId);
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/action-types", projectId)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private int linkCount(UUID holderObjectId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_link WHERE project_id = ? AND (source_object_id = ? OR target_object_id = ?)",
                Integer.class, projectId, holderObjectId, holderObjectId);
    }

    @Test
    void fkPropertyEditCreatesLinkAndRevertRemovesIt() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        UUID deptId = ActionTestFixture.insertObject(jdbc, projectId, ADMIN_ID, otherTypeId,
                "D-001", "{\"dept_code\":\"D-001\"}");
        UUID[] link = ActionTestFixture.insertFkLink(jdbc, projectId, ADMIN_ID,
                otherTypeId, fkHolderTypeId, "dept_code");

        String typeId = createFkType(adminToken, "fk_exec");
        // run 1: assign dept D-001
        String run1 = JsonPath.read(executeParam(adminToken, typeId, "fk-req-1", "deptCode", "D-001",
                        List.of(fkHolderObjectId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"))
                .andReturn().getResponse().getContentAsString(), "$.data.id");

        // link created between holder (target side) and dept object (source side)
        assertThat(linkCount(fkHolderObjectId)).isEqualTo(1);
        Integer createdLogs = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_link_change_log WHERE link_type_id = ? AND change_type = 'CREATED'",
                Integer.class, link[0]);
        assertThat(createdLogs).isEqualTo(1);

        // run 2: switch to dept D-002 — FK holds one value, link is replaced
        UUID dept2Id = ActionTestFixture.insertObject(jdbc, projectId, ADMIN_ID, otherTypeId,
                "D-002", "{\"dept_code\":\"D-002\"}");
        executeParam(adminToken, typeId, "fk-req-2", "deptCode", "D-002", List.of(fkHolderObjectId.toString()))
                .andExpect(status().isOk());
        assertThat(linkCount(fkHolderObjectId)).isEqualTo(1);
        Integer linkToDept2 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_link WHERE project_id = ? " +
                        "AND (source_object_id = ? OR target_object_id = ?) " +
                        "AND (source_object_id = ? OR target_object_id = ?)",
                Integer.class, projectId, fkHolderObjectId, fkHolderObjectId, dept2Id, dept2Id);
        assertThat(linkToDept2).isEqualTo(1);

        // revert run 2: effective falls back to run 1's D-001 reference, link flips back
        String run2 = jdbc.queryForObject(
                "SELECT id FROM action_run WHERE request_id = 'fk-req-2'", String.class);
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-runs/{runId}/revert", projectId, run2)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());
        assertThat(linkCount(fkHolderObjectId)).isEqualTo(1);
        Integer linkBackToDept1 = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_link WHERE project_id = ? " +
                        "AND (source_object_id = ? OR target_object_id = ?) " +
                        "AND (source_object_id = ? OR target_object_id = ?)",
                Integer.class, projectId, fkHolderObjectId, fkHolderObjectId, deptId, deptId);
        assertThat(linkBackToDept1).isEqualTo(1);

        // revert run 1 too: no ACTIVE edits remain, holder's base dept_code is empty -> no link
        mockMvc.perform(post("/api/v1/projects/{projectId}/action-runs/{runId}/revert", projectId, run1)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk());
        assertThat(linkCount(fkHolderObjectId)).isZero();
    }

    @Test
    void fkEditWithMissingReferencedObjectKeepsPropertyWithoutLink() throws Exception {
        jakarta.servlet.http.Cookie adminToken = TestAuth.session(mockMvc, "admin", "admin123");
        ActionTestFixture.insertFkLink(jdbc, projectId, ADMIN_ID, otherTypeId, fkHolderTypeId, "dept_code");
        // note: dept D-404 does not exist
        String typeId = createFkType(adminToken, "fk_missing");
        executeParam(adminToken, typeId, "fk-req-missing", "deptCode", "D-404", List.of(fkHolderObjectId.toString()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("SUCCEEDED"));

        // property edit applied, no link row
        assertThat(linkCount(fkHolderObjectId)).isZero();
        Integer edits = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_property_edit WHERE object_id = ? AND status = 'ACTIVE'",
                Integer.class, fkHolderObjectId);
        assertThat(edits).isEqualTo(1);
    }
}
