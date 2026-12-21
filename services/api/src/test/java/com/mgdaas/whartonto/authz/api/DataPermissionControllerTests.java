package com.mgdaas.whartonto.authz.api;

import com.jayway.jsonpath.JsonPath;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.AfterEach;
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
import org.springframework.test.web.servlet.MvcResult;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * WHONTO-38 Task 9: data-permission management API（目录/规则/授权/手动打标/回填/me）。
 * 每类共享一个隔离项目；除 me（任意成员）外管理端点全部要求 MEMBER_MANAGE。
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DataPermissionControllerTests {

    private static final String ADMIN_ID = "00000000-0000-0000-0000-000000000001";
    private static final String ANALYST_ID = "00000000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private DataAccessEvaluator evaluator;

    private static String projectId;

    private UUID objectTypeId;
    private UUID levelPropertyId;
    private UUID actionTypeId;
    private UUID goldA;
    private UUID goldB;
    private UUID silverC;
    // object_record lineage chain, created lazily by the first insertObject call
    private UUID datasetVersionId;
    private UUID ontologyVersionId;

    @BeforeAll
    static void createIsolatedProjectOnce(@Autowired JdbcTemplate jdbc) {
        projectId = UUID.randomUUID().toString();
        jdbc.update("""
                INSERT INTO project (id, code, name, description, status, created_by)
                VALUES (?, ?, '数据权限管理测试项目', 'data-permission controller 隔离项目', 'ACTIVE', ?)
                """, projectId, "dp-" + projectId.substring(0, 8), ADMIN_ID);
        jdbc.update("""
                INSERT INTO project_member (id, project_id, user_id, role)
                VALUES (?, ?, ?, 'PROJECT_ADMIN'), (?, ?, ?, 'ANALYST')
                """, UUID.randomUUID(), projectId, ADMIN_ID, UUID.randomUUID(), projectId, ANALYST_ID);
    }

    @AfterAll
    static void dropIsolatedProjectOnce(@Autowired JdbcTemplate jdbc) {
        cleanProjectRows(jdbc, projectId);
        jdbc.update("DELETE FROM project_member WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM project WHERE id = ?", projectId);
    }

    @BeforeEach
    void setUp() {
        evaluator.evictProject(UUID.fromString(projectId));
        cleanProjectRows(jdbc, projectId);
        datasetVersionId = null;
        ontologyVersionId = null;
        objectTypeId = insertObjectType("orders");
        levelPropertyId = insertProperty(objectTypeId, "level");
        actionTypeId = insertActionType(objectTypeId, "freeze_order");
        goldA = insertObject(objectTypeId, "ORD-A", "{\"level\":\"GOLD\"}");
        goldB = insertObject(objectTypeId, "ORD-B", "{\"level\":\"GOLD\"}");
        silverC = insertObject(objectTypeId, "ORD-C", "{\"level\":\"SILVER\"}");
    }

    @AfterEach
    void evictCacheAndCleanOutsiders() {
        evaluator.evictProject(UUID.fromString(projectId));
        // 非成员 fixture 兜底清理（auth_session_audit/api_token 无级联，须先删；其余随 FK 级联）
        jdbc.update("""
                DELETE FROM auth_session_audit WHERE user_id IN (
                    SELECT id FROM user_account WHERE username LIKE 'dp-outsider-%')
                """);
        jdbc.update("""
                DELETE FROM api_token WHERE user_id IN (
                    SELECT id FROM user_account WHERE username LIKE 'dp-outsider-%')
                """);
        jdbc.update("DELETE FROM user_account WHERE username LIKE 'dp-outsider-%'");
    }

    private static void cleanProjectRows(JdbcTemplate jdbc, String projectId) {
        jdbc.update("DELETE FROM audit_event WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_marking WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM member_data_grant WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM member_marking_clearance WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM marking_rule WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM security_marking WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM object_record WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM dataset_version WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_field WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_dataset WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_schema_snapshot WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM data_source WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_version WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM action_type WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_property WHERE project_id = ?", projectId);
        jdbc.update("DELETE FROM ontology_object_type WHERE project_id = ?", projectId);
    }

    /* ===== fixtures ===== */

    private UUID insertObjectType(String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, status, created_by)
                VALUES (?, ?, ?, ?, 'ACTIVE', ?)
                """, id, projectId, code, code, ADMIN_ID);
        return id;
    }

    private UUID insertProperty(UUID typeId, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type)
                VALUES (?, ?, ?, ?, ?, 'STRING')
                """, id, projectId, typeId, code, code);
        return id;
    }

    private UUID insertActionType(UUID typeId, String code) {
        UUID id = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO action_type (id, project_id, code, name, target_object_type_id, status)
                VALUES (?, ?, ?, ?, ?, 'ENABLED')
                """, id, projectId, code, code, typeId);
        return id;
    }

    /** First call builds the source → snapshot → dataset → version chain once per test. */
    private UUID insertObject(UUID typeId, String primaryKey, String effectiveJson) {
        if (datasetVersionId == null) {
            UUID sourceId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO data_source (id, project_id, name, code, type, config_json, external_ref_json, status, created_by)
                    VALUES (?, ?, 'DP fixture', ?, 'POSTGRES', '{}', '{}', 'ACTIVE', ?)
                    """, sourceId, projectId, "src-" + sourceId.toString().substring(0, 8), ADMIN_ID);
            UUID snapshotId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO data_schema_snapshot (id, project_id, data_source_id, snapshot_json, created_by)
                    VALUES (?, ?, ?, '{}', ?)
                    """, snapshotId, projectId, sourceId, ADMIN_ID);
            UUID datasetId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO data_dataset (
                        id, project_id, data_source_id, schema_snapshot_id, code, name, dataset_type,
                        external_name, sync_mode, locator_json
                    ) VALUES (?, ?, ?, ?, ?, ?, 'TABLE', ?, 'FULL_REFRESH',
                        '{"schema":"staging","table":"objects"}' FORMAT JSON)
                    """, datasetId, projectId, sourceId, snapshotId,
                    "ds-" + datasetId.toString().substring(0, 8), "ds", "staging.objects");
            datasetVersionId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO dataset_version (
                        id, project_id, dataset_id, version_no, schema_snapshot_id, status, active_slot,
                        data_locator_json, created_by
                    ) VALUES (?, ?, ?, 1, ?, 'COMMITTED', 1,
                        '{"schema":"staging","table":"objects"}' FORMAT JSON, ?)
                    """, datasetVersionId, projectId, datasetId, snapshotId, ADMIN_ID);
            Long maxVersionNo = jdbc.queryForObject(
                    "SELECT COALESCE(MAX(version_no), 0) FROM ontology_version WHERE project_id = ?",
                    Long.class, projectId);
            ontologyVersionId = UUID.randomUUID();
            jdbc.update("""
                    INSERT INTO ontology_version (id, project_id, version_no, schema_snapshot, published_by)
                    VALUES (?, ?, ?, '{}', ?)
                    """, ontologyVersionId, projectId, maxVersionNo + 1, ADMIN_ID);
        }
        UUID objectId = UUID.randomUUID();
        // FORMAT JSON: H2 JSON 列存字符串字面量会双重编码（Task 7/8 测试同型），必须按 JSON 值绑定
        jdbc.update("""
                INSERT INTO object_record (id, project_id, object_type_id, ontology_version_id, source_version,
                    primary_key, base_properties, effective_properties, content_hash, object_version,
                    created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, now(), now())
                """, objectId, projectId, typeId, ontologyVersionId, datasetVersionId,
                primaryKey, effectiveJson, effectiveJson, "hash-" + primaryKey);
        return objectId;
    }

    /* ===== request helpers ===== */

    private jakarta.servlet.http.Cookie session(String username) throws Exception {
        MvcResult result = mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"" + username + "\",\"password\":\"" + username + "\"}"))
                .andExpect(status().isOk())
                .andReturn();
        return result.getResponse().getCookie("WHARTONTO_SESSION");
    }

    private String base() {
        return "/api/v1/projects/" + projectId + "/data-permissions";
    }

    private String createMarking(jakarta.servlet.http.Cookie admin, String code) throws Exception {
        String response = mockMvc.perform(post(base() + "/markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"%s\",\"name\":\"%s 标记\",\"description\":\"d\",\"color\":\"#112233\"}"
                                .formatted(code, code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value(code))
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String createGoldRule(jakarta.servlet.http.Cookie admin, String name, String markingId) throws Exception {
        String response = mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": {"kind":"PREDICATE","operator":"EQ","property":"level","value":"GOLD"}
                                }
                                """.formatted(name, objectTypeId, markingId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private String createAlwaysTrueRule(jakarta.servlet.http.Cookie admin, String name, String markingId) throws Exception {
        String response = mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "%s",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": null
                                }
                                """.formatted(name, objectTypeId, markingId)))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(response, "$.data.id");
    }

    private int countAudit(String eventType) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM audit_event WHERE project_id = ? AND event_type = ?",
                Integer.class, projectId, eventType);
    }

    private int countObjectMarkings(String markingId) {
        return jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_marking WHERE project_id = ? AND marking_id = ?",
                Integer.class, projectId, markingId);
    }

    /** H2 JSON 字符串标量渲染为带外层引号（双重编码），断言前剥一层。 */
    private static String text(Object value) {
        if (value == null) return null;
        String s = String.valueOf(value);
        if (s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"")) {
            return s.substring(1, s.length() - 1).replace("\\\"", "\"");
        }
        return s;
    }

    /** 非成员用户：有本地凭据可登录（login=password），但无 project_member 行。 */
    private jakarta.servlet.http.Cookie outsiderSession(String login) throws Exception {
        jdbc.update("""
                INSERT INTO user_account (id, username, display_name, email, status, system_role)
                VALUES (?, ?, '非成员', NULL, 'ACTIVE', 'USER')
                """, UUID.randomUUID(), login);
        var identity = jdbc.queryForMap(
                "SELECT id FROM user_account WHERE username = ?", login);
        UUID userId = UUID.fromString(identity.get("id").toString());
        UUID identityId = UUID.randomUUID();
        jdbc.update("""
                INSERT INTO user_identity (id, user_id, identity_type, login_name, source_status)
                VALUES (?, ?, 'LOCAL', ?, 'ACTIVE')
                """, identityId, userId, login);
        jdbc.update("""
                INSERT INTO local_credential (user_identity_id, password_hash, password_algorithm, force_change)
                VALUES (?, ?, 'NOOP_LEGACY', false)
                """, identityId, "{noop}" + login);
        jdbc.update("""
                INSERT INTO system_role_assignment (user_id, role_source, system_role)
                VALUES (?, 'LOCAL', 'USER')
                """, userId);
        return session(login);
    }

    /* ===== 标记目录 ===== */

    @Test
    void markingCrudRoundTripWithAudits() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "CONFIDENTIAL");

        mockMvc.perform(get(base() + "/markings").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(markingId))
                .andExpect(jsonPath("$.data[0].color").value("#112233"));

        mockMvc.perform(post(base() + "/markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"CONFIDENTIAL\",\"name\":\"dup\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MARKING_CODE_EXISTS"));

        mockMvc.perform(patch(base() + "/markings/" + markingId)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"机密\",\"color\":\"#445566\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("机密"))
                .andExpect(jsonPath("$.data.color").value("#445566"));

        mockMvc.perform(delete(base() + "/markings/" + markingId)
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk());

        mockMvc.perform(get(base() + "/markings").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(0));

        assertThat(countAudit("MARKING_CREATED")).isEqualTo(1);
        assertThat(countAudit("MARKING_UPDATED")).isEqualTo(1);
        assertThat(countAudit("MARKING_DELETED")).isEqualTo(1);

        mockMvc.perform(delete(base() + "/markings/" + UUID.randomUUID())
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("MARKING_NOT_FOUND"));
    }

    @Test
    void markingDeleteBlockedByObjectMarkingIs409() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "SEALED");

        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\"],\"markingId\":\"%s\",\"reason\":\"manual\"}"
                                .formatted(goldA, markingId)))
                .andExpect(status().isOk());

        mockMvc.perform(delete(base() + "/markings/" + markingId)
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MARKING_IN_USE"));

        assertThat(countObjectMarkings(markingId)).isEqualTo(1);
    }

    @Test
    void markingDeleteBlockedByRuleIs409() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "RULEBOUND");
        createGoldRule(admin, "gold-rule", markingId);

        mockMvc.perform(delete(base() + "/markings/" + markingId)
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("MARKING_IN_USE"));
    }

    @Test
    void markingDeleteCascadesClearanceRows() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "CLEARABLE");

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[],\"clearanceMarkingIds\":[\"%s\"],\"reason\":\"r\"}"
                                .formatted(markingId)))
                .andExpect(status().isOk());

        mockMvc.perform(delete(base() + "/markings/" + markingId)
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk());

        Integer clearances = jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_marking_clearance WHERE project_id = ?",
                Integer.class, projectId);
        assertThat(clearances).isZero();
    }

    /* ===== 规则 ===== */

    @Test
    void ruleCrudValidatesConditionAndTogglesEnabled() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "RULEMARK");

        String ruleId = createGoldRule(admin, "gold-eq", markingId);
        assertThat(ruleId).isNotBlank();

        mockMvc.perform(get(base() + "/marking-rules").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].enabled").value(true))
                .andExpect(jsonPath("$.data[0].condition.operator").value("EQ"))
                .andExpect(jsonPath("$.data[0].condition.property").value("level"))
                // 条件可读摘要：属性 code 无显示名差异时原样保留，操作符映射为符号
                .andExpect(jsonPath("$.data[0].conditionSummary").value("level = GOLD"));

        // 非法操作符 → 400（复用 OBJECT_QUERY_* 结构校验）
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "bad-op",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": {"kind":"PREDICATE","operator":"BOGUS","property":"level","value":"GOLD"}
                                }
                                """.formatted(objectTypeId, markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_QUERY_OPERATOR_INVALID"));

        // 未声明属性 → 400
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "bad-prop",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": {"kind":"PREDICATE","operator":"EQ","property":"nope","value":"GOLD"}
                                }
                                """.formatted(objectTypeId, markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_QUERY_PROPERTY_INVALID"));

        // GROUP 结构：缺 children → 400
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "bad-group",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": {"kind":"GROUP","operator":"AND"}
                                }
                                """.formatted(objectTypeId, markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_QUERY_GROUP_INVALID"));

        // markingId 引用不存在 → 400
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "bad-marking",
                                  "objectTypeId": "%s",
                                  "markingId": "%s"
                                }
                                """.formatted(objectTypeId, UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REFERENCED_MARKING_NOT_FOUND"));

        // 缺 name → 400 参数校验
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectTypeId\":\"%s\",\"markingId\":\"%s\"}"
                                .formatted(objectTypeId, markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));

        // null condition = 恒真规则
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"match-all\",\"objectTypeId\":\"%s\",\"markingId\":\"%s\"}"
                                .formatted(objectTypeId, markingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.condition").doesNotExist())
                // 恒真规则的条件摘要固定文案
                .andExpect(jsonPath("$.data.conditionSummary").value("恒真（匹配全部行）"))
                .andExpect(jsonPath("$.data.enabled").value(true));

        // 重名 → 400
        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"name\":\"gold-eq\",\"objectTypeId\":\"%s\",\"markingId\":\"%s\"}"
                                .formatted(objectTypeId, markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("MARKING_RULE_NAME_EXISTS"));

        // enabled 开关
        mockMvc.perform(patch(base() + "/marking-rules/" + ruleId)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"enabled\":false}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.enabled").value(false));

        mockMvc.perform(delete(base() + "/marking-rules/" + ruleId)
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk());

        mockMvc.perform(get(base() + "/marking-rules").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        assertThat(countAudit("MARKING_RULE_CREATED")).isEqualTo(2);
        assertThat(countAudit("MARKING_RULE_UPDATED")).isEqualTo(1);
        assertThat(countAudit("MARKING_RULE_DELETED")).isEqualTo(1);
    }

    @Test
    void ruleAcceptsContainsOnEnumPropertyAndRejectsOnNumberProperty() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "ENUMMARK");
        jdbc.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, rule_json, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'customer_type', '客户类型', 'enum', false, '{"enumValues":["对公","个人"]}', 2),
                       (RANDOM_UUID(), ?, ?, 'amount', '金额', 'number', false, '{}', 3)
                """, projectId, objectTypeId, projectId, objectTypeId);

        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "enum-contains",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": {"kind":"PREDICATE","operator":"CONTAINS","property":"customer_type","value":"对公"}
                                }
                                """.formatted(objectTypeId, markingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.condition.operator").value("CONTAINS"))
                .andExpect(jsonPath("$.data.condition.property").value("customer_type"));

        mockMvc.perform(post(base() + "/marking-rules")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "number-contains",
                                  "objectTypeId": "%s",
                                  "markingId": "%s",
                                  "condition": {"kind":"PREDICATE","operator":"CONTAINS","property":"amount","value":"100"}
                                }
                                """.formatted(objectTypeId, markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_QUERY_OPERATOR_INVALID"));
    }

    @Test
    void ruleBackfillMarksMatchingRowsAndAudits() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "BACKFILL");
        String ruleId = createGoldRule(admin, "backfill-gold", markingId);

        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.ruleId").value(ruleId))
                .andExpect(jsonPath("$.data.evaluated").value(3))
                .andExpect(jsonPath("$.data.matched").value(2))
                .andExpect(jsonPath("$.data.applied").value(2));

        assertThat(countObjectMarkings(markingId)).isEqualTo(2);
        String source = jdbc.queryForObject(
                "SELECT source FROM object_marking WHERE project_id = ? AND object_record_id = ? AND marking_id = ?",
                String.class, projectId, goldA, markingId);
        assertThat(source).isEqualTo("RULE");

        String payload = jdbc.queryForObject(
                "SELECT CAST(payload_json AS VARCHAR) FROM audit_event WHERE project_id = ? AND event_type = 'MARKING_RULE_BACKFILL_RUN'",
                String.class, projectId);
        assertThat(text(payload)).contains("\"evaluated\":3").contains("\"matched\":2").contains("\"applied\":2")
                // 审计 payload 的条件摘要同步使用可读形式
                .contains("level = GOLD");

        // 二次回填：命中口径仍为规则命中行数（不再恒为 0），新增打标为 0（幂等）
        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluated").value(3))
                .andExpect(jsonPath("$.data.matched").value(2))
                .andExpect(jsonPath("$.data.applied").value(0));
        assertThat(countObjectMarkings(markingId)).isEqualTo(2);
    }

    @Test
    void ruleBackfillMatchedCountsRuleHitsEvenWhenRowsAlreadyMarked() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "HITS");
        String ruleId = createGoldRule(admin, "hits-gold", markingId);

        // 先手动把两行 GOLD 全部打上 MANUAL 标 → 回填：命中 2（规则口径）但新增 0（既有行保留）
        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\",\"%s\"],\"markingId\":\"%s\",\"reason\":\"pre-marked\"}"
                                .formatted(goldA, goldB, markingId)))
                .andExpect(status().isOk());

        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluated").value(3))
                .andExpect(jsonPath("$.data.matched").value(2))
                .andExpect(jsonPath("$.data.applied").value(0));

        Integer manualRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM object_marking WHERE project_id = ? AND marking_id = ? AND source = 'MANUAL'",
                Integer.class, projectId, markingId);
        assertThat(manualRows).isEqualTo(2);
    }

    @Test
    void ruleBackfillOnAlwaysTrueRuleMatchesAllRows() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "ALWAYS");
        String ruleId = createAlwaysTrueRule(admin, "always-true", markingId);

        // 恒真规则（condition=null）：命中 = 该类型全部行
        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluated").value(3))
                .andExpect(jsonPath("$.data.matched").value(3))
                .andExpect(jsonPath("$.data.applied").value(3));

        // 条件收紧后（level EQ GOLD）：命中回落到 2，既有 1 行 SILVER 标记不自动撤销
        mockMvc.perform(patch(base() + "/marking-rules/" + ruleId)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"condition\":{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"level\",\"value\":\"GOLD\"}}"))
                .andExpect(status().isOk());

        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matched").value(2))
                .andExpect(jsonPath("$.data.applied").value(0));
        assertThat(countObjectMarkings(markingId)).isEqualTo(3);
    }

    @Test
    void ruleBackfillDoesNotOverwriteManualMarking() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "GUARDED");
        String ruleId = createGoldRule(admin, "guard-gold", markingId);

        // 手动打标 GOLD A，随后回填：A 的 MANUAL 行不得被规则覆盖
        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\"],\"markingId\":\"%s\",\"reason\":\"keep-manual\"}"
                                .formatted(goldA, markingId)))
                .andExpect(status().isOk());

        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluated").value(3))
                .andExpect(jsonPath("$.data.matched").value(2))
                .andExpect(jsonPath("$.data.applied").value(1));

        var manualRow = jdbc.queryForMap(
                "SELECT source, granted_reason FROM object_marking WHERE project_id = ? AND object_record_id = ? AND marking_id = ?",
                projectId, goldA, markingId);
        assertThat(manualRow.get("source")).isEqualTo("MANUAL");
        assertThat(text(manualRow.get("granted_reason"))).contains("keep-manual");
    }

    /* ===== 成员授权 ===== */

    @Test
    void memberListAndGetExposeGrantConfiguration() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "MEMBER");

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "grants": [
                                    {"grantType":"OBJECT_TYPE_DENY","objectTypeId":"%s"},
                                    {"grantType":"ACTION_APPLY_DENY","actionTypeId":"%s"}
                                  ],
                                  "clearanceMarkingIds": ["%s"],
                                  "reason": "初始配置"
                                }
                                """.formatted(objectTypeId, actionTypeId, markingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.userId").value(ANALYST_ID))
                .andExpect(jsonPath("$.data.grants.length()").value(2))
                .andExpect(jsonPath("$.data.clearanceMarkingIds[0]").value(markingId));

        mockMvc.perform(get(base() + "/members").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@.userId=='" + ANALYST_ID + "')].grantCount").value(2))
                .andExpect(jsonPath("$.data[?(@.userId=='" + ANALYST_ID + "')].clearanceCount").value(1))
                .andExpect(jsonPath("$.data[?(@.userId=='" + ANALYST_ID + "')].role").value("ANALYST"));

        mockMvc.perform(get(base() + "/members/" + ANALYST_ID).cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.grants.length()").value(2))
                .andExpect(jsonPath("$.data.clearanceMarkingIds.length()").value(1));

        mockMvc.perform(get(base() + "/members/" + UUID.randomUUID()).cookie(admin))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_MEMBER_NOT_FOUND"));

        assertThat(countAudit("MEMBER_DATA_GRANT_UPSERTED")).isEqualTo(1);
    }

    @Test
    void memberPutReplacesGrantsAndEvictsProfileCache() throws Exception {
        var admin = session("admin");

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"OBJECT_TYPE_DENY\",\"objectTypeId\":\"%s\"}],\"clearanceMarkingIds\":[]}"
                                .formatted(objectTypeId)))
                .andExpect(status().isOk());

        var first = evaluator.profile(UUID.fromString(projectId), UUID.fromString(ANALYST_ID));
        assertThat(first.unrestricted()).isFalse();
        assertThat(first.objectTypeDenies()).containsExactly(objectTypeId);

        // 全量替换：换成属性 deny，旧类型 deny 必须消失且缓存立即反映（evictProject 证据）
        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"PROPERTY_VIEW_DENY\",\"propertyId\":\"%s\"}],\"clearanceMarkingIds\":[]}"
                                .formatted(levelPropertyId)))
                .andExpect(status().isOk());

        Integer grantRows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_data_grant WHERE project_id = ? AND user_id = ?",
                Integer.class, projectId, ANALYST_ID);
        assertThat(grantRows).isEqualTo(1);

        var second = evaluator.profile(UUID.fromString(projectId), UUID.fromString(ANALYST_ID));
        assertThat(second.objectTypeDenies()).isEmpty();
        assertThat(second.propertyViewDenies()).containsExactly(levelPropertyId);
    }

    @Test
    void memberPutRejectsUnknownReferences() throws Exception {
        var admin = session("admin");

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"PROPERTY_VIEW_DENY\",\"propertyId\":\"%s\"}],\"clearanceMarkingIds\":[]}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REFERENCED_PROPERTY_NOT_FOUND"));

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"ACTION_APPLY_DENY\",\"actionTypeId\":\"%s\"}],\"clearanceMarkingIds\":[]}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REFERENCED_ACTION_TYPE_NOT_FOUND"));

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"OBJECT_TYPE_DENY\",\"objectTypeId\":\"%s\"}],\"clearanceMarkingIds\":[]}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REFERENCED_OBJECT_TYPE_NOT_FOUND"));

        // clearance 引用不存在的 marking → 400
        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[],\"clearanceMarkingIds\":[\"%s\"]}"
                                .formatted(UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REFERENCED_MARKING_NOT_FOUND"));

        // OBJECT_TYPE_DENY 缺 objectTypeId → 400
        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"OBJECT_TYPE_DENY\"}],\"clearanceMarkingIds\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("GRANT_ENTRY_INVALID"));

        // 非法 grantType → 400
        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[{\"grantType\":\"MYSTERY\"}],\"clearanceMarkingIds\":[]}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("GRANT_ENTRY_INVALID"));

        // 目标用户不是项目成员 → 404
        mockMvc.perform(put(base() + "/members/" + UUID.randomUUID())
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[],\"clearanceMarkingIds\":[]}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_MEMBER_NOT_FOUND"));

        Integer rows = jdbc.queryForObject(
                "SELECT COUNT(*) FROM member_data_grant WHERE project_id = ?", Integer.class, projectId);
        assertThat(rows).isZero();
    }

    @Test
    void memberPutEmitsClearanceDiffAudits() throws Exception {
        var admin = session("admin");
        String m1 = createMarking(admin, "L1");
        String m2 = createMarking(admin, "L2");
        String m3 = createMarking(admin, "L3");

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[],\"clearanceMarkingIds\":[\"%s\",\"%s\"]}".formatted(m1, m2)))
                .andExpect(status().isOk());

        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[],\"clearanceMarkingIds\":[\"%s\",\"%s\"]}".formatted(m2, m3)))
                .andExpect(status().isOk());

        // granted: m1, m2 (第一次) + m3 (第二次) = 3；revoked: m1 = 1
        assertThat(countAudit("MEMBER_CLEARANCE_GRANTED")).isEqualTo(3);
        String lastGranted = jdbc.queryForObject(
                "SELECT CAST(payload_json AS VARCHAR) FROM audit_event WHERE project_id = ? AND event_type = 'MEMBER_CLEARANCE_GRANTED' ORDER BY created_at DESC LIMIT 1",
                String.class, projectId);
        assertThat(text(lastGranted)).contains(m3).doesNotContain(m1);

        String revoked = jdbc.queryForObject(
                "SELECT CAST(payload_json AS VARCHAR) FROM audit_event WHERE project_id = ? AND event_type = 'MEMBER_CLEARANCE_REVOKED'",
                String.class, projectId);
        assertThat(text(revoked)).contains(m1);
    }

    /* ===== 手动打标 ===== */

    @Test
    void manualApplyAndRemoveObjectMarkingsWithAudits() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "MANUALOP");
        String ruleId = createGoldRule(admin, "manual-guard", markingId);

        // 先回填让 A/B 带 RULE 标记，再手动覆盖 A → source=MANUAL、rule 引用清空
        mockMvc.perform(post(base() + "/marking-rules/" + ruleId + "/backfill")
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isOk());

        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\"],\"markingId\":\"%s\",\"reason\":\"manual ops\"}"
                                .formatted(goldA, markingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(1));

        var row = jdbc.queryForMap(
                "SELECT source, marking_rule_id, granted_reason FROM object_marking WHERE project_id = ? AND object_record_id = ? AND marking_id = ?",
                projectId, goldA, markingId);
        assertThat(row.get("source")).isEqualTo("MANUAL");
        assertThat(row.get("marking_rule_id")).isNull();
        assertThat(text(row.get("granted_reason"))).contains("manual ops");

        // 重复 apply（含已打标对象）：applied=2，总行数 3（A/B 已有，C 新增）
        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\",\"%s\"],\"markingId\":\"%s\"}"
                                .formatted(goldA, silverC, markingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.applied").value(2));
        assertThat(countObjectMarkings(markingId)).isEqualTo(3);

        // DELETE 撤标（含 RULE 来源）
        mockMvc.perform(delete(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\",\"%s\"],\"markingId\":\"%s\"}"
                                .formatted(goldA, goldB, markingId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.removed").value(2));

        assertThat(countObjectMarkings(markingId)).isEqualTo(1);

        String appliedPayload = jdbc.queryForObject(
                "SELECT CAST(payload_json AS VARCHAR) FROM audit_event WHERE project_id = ? AND event_type = 'OBJECT_MARKING_APPLIED' ORDER BY created_at DESC LIMIT 1",
                String.class, projectId);
        assertThat(text(appliedPayload)).contains("\"source\":\"MANUAL\"");
        assertThat(countAudit("OBJECT_MARKING_REMOVED")).isEqualTo(1);
    }

    @Test
    void manualApplyValidatesReferences() throws Exception {
        var admin = session("admin");
        String markingId = createMarking(admin, "VALIDATE");

        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\"],\"markingId\":\"%s\"}"
                                .formatted(UUID.randomUUID(), markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("OBJECT_MARKING_REQUEST_INVALID"));

        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"%s\"],\"markingId\":\"%s\"}"
                                .formatted(goldA, UUID.randomUUID())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("REFERENCED_MARKING_NOT_FOUND"));

        mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[],\"markingId\":\"%s\"}".formatted(markingId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_FAILED"));
    }

    /* ===== me ===== */

    @Test
    void meReturnsEffectiveProfileShapeForAdminAnalystAndForbiddenForOutsider() throws Exception {
        var admin = session("admin");
        var analyst = session("analyst");

        mockMvc.perform(get(base() + "/me").cookie(admin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unrestricted").value(true))
                .andExpect(jsonPath("$.data.objectTypeDenyIds.length()").value(0))
                .andExpect(jsonPath("$.data.propertyViewDenyCodes.length()").value(0))
                .andExpect(jsonPath("$.data.propertyEditDenyIds.length()").value(0))
                .andExpect(jsonPath("$.data.actionApplyDenyIds.length()").value(0))
                .andExpect(jsonPath("$.data.clearanceMarkingIds.length()").value(0))
                .andExpect(jsonPath("$.data.allMarkingIds.length()").value(0));

        // 零配置项目：ANALYST 同样 unrestricted（任何成员可读自己的 deny 集）
        mockMvc.perform(get(base() + "/me").cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unrestricted").value(true))
                .andExpect(jsonPath("$.data.objectTypeDenyIds.length()").value(0))
                .andExpect(jsonPath("$.data.propertyViewDenyCodes.length()").value(0))
                .andExpect(jsonPath("$.data.propertyEditDenyIds.length()").value(0))
                .andExpect(jsonPath("$.data.actionApplyDenyIds.length()").value(0))
                .andExpect(jsonPath("$.data.clearanceMarkingIds.length()").value(0))
                .andExpect(jsonPath("$.data.allMarkingIds.length()").value(0));

        // 非成员（无 project_member 行）→ 403 PROJECT_FORBIDDEN
        var outsider = outsiderSession("dp-outsider-" + UUID.randomUUID().toString().substring(0, 8));
        mockMvc.perform(get(base() + "/me").cookie(outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void meReflectsAnalystDeniesOnceProjectConfigured() throws Exception {
        var admin = session("admin");
        var analyst = session("analyst");
        String markingId = createMarking(admin, "MEREAL");

        // 有配置后 ANALYST 不再 unrestricted；deny 集与 clearance 如实回显
        mockMvc.perform(put(base() + "/members/" + ANALYST_ID)
                        .with(csrf())
                        .cookie(admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "grants": [
                                    {"grantType":"OBJECT_TYPE_DENY","objectTypeId":"%s"},
                                    {"grantType":"ACTION_APPLY_DENY","actionTypeId":"%s"}
                                  ],
                                  "clearanceMarkingIds": ["%s"],
                                  "reason": "me 回显"
                                }
                                """.formatted(objectTypeId, actionTypeId, markingId)))
                .andExpect(status().isOk());

        mockMvc.perform(get(base() + "/me").cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.unrestricted").value(false))
                .andExpect(jsonPath("$.data.objectTypeDenyIds.length()").value(1))
                .andExpect(jsonPath("$.data.objectTypeDenyIds[0]").value(objectTypeId.toString()))
                .andExpect(jsonPath("$.data.actionApplyDenyIds.length()").value(1))
                .andExpect(jsonPath("$.data.actionApplyDenyIds[0]").value(actionTypeId.toString()))
                .andExpect(jsonPath("$.data.clearanceMarkingIds.length()").value(1))
                .andExpect(jsonPath("$.data.clearanceMarkingIds[0]").value(markingId))
                .andExpect(jsonPath("$.data.allMarkingIds.length()").value(1));
    }

    /* ===== 权限：ANALYST 全部 403 ===== */

    @Test
    void analystIsForbiddenOnManagementEndpoints() throws Exception {
        var analyst = session("analyst");

        org.springframework.test.web.servlet.ResultActions[] checks = {
                mockMvc.perform(get(base() + "/markings").cookie(analyst)),
                mockMvc.perform(post(base() + "/markings")
                        .with(csrf())
                        .cookie(analyst)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"X\",\"name\":\"x\"}")),
                mockMvc.perform(delete(base() + "/markings/" + UUID.randomUUID())
                        .with(csrf())
                        .cookie(analyst)),
                mockMvc.perform(get(base() + "/marking-rules").cookie(analyst)),
                mockMvc.perform(post(base() + "/marking-rules/" + UUID.randomUUID() + "/backfill")
                        .with(csrf())
                        .cookie(analyst)),
                mockMvc.perform(get(base() + "/members").cookie(analyst)),
                mockMvc.perform(put(base() + "/members/" + ADMIN_ID)
                        .with(csrf())
                        .cookie(analyst)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"grants\":[],\"clearanceMarkingIds\":[]}")),
                mockMvc.perform(post(base() + "/object-markings")
                        .with(csrf())
                        .cookie(analyst)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"" + goldA + "\"],\"markingId\":\"" + UUID.randomUUID() + "\"}")),
                mockMvc.perform(delete(base() + "/object-markings")
                        .with(csrf())
                        .cookie(analyst)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"objectIds\":[\"" + goldA + "\"],\"markingId\":\"" + UUID.randomUUID() + "\"}"))
        };
        for (org.springframework.test.web.servlet.ResultActions check : checks) {
            check.andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        }
    }
}
