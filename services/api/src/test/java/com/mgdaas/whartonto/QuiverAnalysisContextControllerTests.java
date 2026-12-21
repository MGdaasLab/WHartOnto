package com.mgdaas.whartonto;

import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuiverAnalysisContextControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String ANALYST_ID = "00000000-0000-0000-0000-000000000002";
    private static final String OBJECT_TYPE_ID = "87100000-0000-0000-0000-000000000001";
    private static final String ONTOLOGY_VERSION_ID = "87100000-0000-0000-0000-000000000002";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void setUp() {
        TestAuth.setLocalPassword(jdbcTemplate, "admin", "admin123");
        TestAuth.setLocalPassword(jdbcTemplate, "analyst", "viewer123");
        deleteFixtures();
        jdbcTemplate.update("""
                INSERT INTO ontology_object_type (id, project_id, code, name, primary_key_property, status, created_by)
                VALUES (?, ?, 'quiver_ctx_customer', 'Quiver Ctx Customer', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, OBJECT_TYPE_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'status', 'Status', 'string', false, 1)
                """, PROJECT_ID, OBJECT_TYPE_ID);
        insertObject("a", "{\"status\":\"ACTIVE\"}");
        insertObject("b", "{\"status\":\"ACTIVE\"}");
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    @Test
    void createsContextFromQueryAndReportsHitCount() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "sourceType":"QUERY",
                                  "query":{
                                    "objectTypeId":"%s",
                                    "where":{"kind":"PREDICATE","operator":"EQ","property":"status","value":"ACTIVE"},
                                    "sort":[{"field":"primaryKey","direction":"ASC"}],
                                    "page":0,"size":50
                                  }
                                }
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceType").value("QUERY"))
                .andExpect(jsonPath("$.data.objectTypeId").value(OBJECT_TYPE_ID))
                .andExpect(jsonPath("$.data.summary.hitCount").value(2))
                .andReturn().getResponse().getContentAsString();
        String contextId = JsonPath.read(created, "$.data.id");

        mockMvc.perform(get("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, contextId)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(contextId));

        mockMvc.perform(get("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));
    }

    @Test
    void createsContextFromVisibleObjectSetAndRejectsCrossProjectSet() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");
        String setId = createDynamicSet(token);

        mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"sourceType":"OBJECT_SET","objectSetId":"%s"}
                                """.formatted(setId))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceType").value("OBJECT_SET"))
                .andExpect(jsonPath("$.data.objectSetId").value(setId))
                .andExpect(jsonPath("$.data.objectSetName").value("Quiver 来源集"));

        // cross-project or nonexistent set id is rejected
        mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"sourceType":"OBJECT_SET","objectSetId":"%s"}
                                """.formatted("99999999-0000-0000-0000-000000000001"))
                        .cookie(token))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CONTEXT_SOURCE_INVALID"));
    }

    @Test
    void objectSetContextCarriesItsSetIdAndNoReplayableQuery() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");
        String setId = createDynamicSet(token,
                "{\"kind\":\"PREDICATE\",\"operator\":\"EQ\",\"property\":\"status\",\"value\":\"ACTIVE\"}");

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"sourceType":"OBJECT_SET","objectSetId":"%s"}
                                """.formatted(setId))
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.hitCount").value(2))
                .andReturn().getResponse().getContentAsString();
        String contextId = JsonPath.read(created, "$.data.id");

        // 打开看板时走 GET:对象集来源靠 objectSetId 回读成员,query 按 V49 约束必须为空,
        // 所以前端只能对齐对象类型 + 自行解析对象集成员(见 QuiverPage 的 OBJECT_SET 分支)。
        mockMvc.perform(get("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, contextId)
                        .cookie(token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.sourceType").value("OBJECT_SET"))
                .andExpect(jsonPath("$.data.objectSetId").value(setId))
                .andExpect(jsonPath("$.data.objectTypeId").value(OBJECT_TYPE_ID))
                .andExpect(jsonPath("$.data.query").doesNotExist());
    }

    @Test
    void deletingAnObjectSetCascadesItsAnalysisContexts() throws Exception {
        var token = TestAuth.session(mockMvc, "analyst", "viewer123");
        String setId = createDynamicSet(token);
        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"sourceType":"OBJECT_SET","objectSetId":"%s"}
                                """.formatted(setId))
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String contextId = JsonPath.read(created, "$.data.id");

        // 对象集被删除后,引用它的分析上下文既不可读也无法回放(前端靠 objectSetId 重新取成员),
        // 所以必须级联删除。若退化成 SET NULL,V49 的 ck_analysis_context_source_payload
        // 会拒绝该更新,对象集从此永久删不掉(见 analysis_context.object_set_id 的外键)。
        mockMvc.perform(delete("/api/v1/projects/{projectId}/object-sets/{id}", PROJECT_ID, setId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, contextId)
                        .cookie(token))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CONTEXT_NOT_FOUND"));
    }

    @Test
    void invalidRequestFailsAndDeleteRequiresOwnership() throws Exception {
        var analyst = TestAuth.session(mockMvc, "analyst", "viewer123");
        var admin = TestAuth.session(mockMvc, "admin", "admin123");

        mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("{\"sourceType\":\"WHATEVER\"}")
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CONTEXT_REQUEST_INVALID"));

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/analysis-contexts", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {"sourceType":"QUERY","query":{"objectTypeId":"%s","where":null,"sort":[],"page":0,"size":50}}
                                """.formatted(OBJECT_TYPE_ID))
                        .cookie(analyst))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String contextId = JsonPath.read(created, "$.data.id");

        // admin (PROJECT_ADMIN, not the owner) can still delete per policy? No: owner-only for contexts.
        mockMvc.perform(delete("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, contextId)
                        .with(csrf())
                        .cookie(admin))
                .andExpect(status().isForbidden());

        mockMvc.perform(delete("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, contextId)
                        .with(csrf())
                        .cookie(analyst))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/analysis-contexts/{id}", PROJECT_ID, contextId)
                        .cookie(analyst))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CONTEXT_NOT_FOUND"));
    }

    private String createDynamicSet(jakarta.servlet.http.Cookie token) throws Exception {
        return createDynamicSet(token, "null");
    }

    private String createDynamicSet(jakarta.servlet.http.Cookie token, String where) throws Exception {
        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/object-sets", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content("""
                                {
                                  "name":"Quiver 来源集",
                                  "mode":"DYNAMIC",
                                  "visibility":"PROJECT",
                                  "query":{"objectTypeId":"%s","where":%s,"sort":[],"page":0,"size":50}
                                }
                                """.formatted(OBJECT_TYPE_ID, where))
                        .cookie(token))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return JsonPath.read(created, "$.data.id");
    }

    private void insertObject(String primaryKey, String properties) {
        jdbcTemplate.update("""
                INSERT INTO object_record (
                    id, project_id, object_type_id, ontology_version_id, primary_key,
                    base_properties, effective_properties, content_hash, object_version, source_version
                ) VALUES (RANDOM_UUID(), ?, ?, ?, ?, ? FORMAT JSON, ? FORMAT JSON, ?, 1, RANDOM_UUID())
                """,
                PROJECT_ID, OBJECT_TYPE_ID, ONTOLOGY_VERSION_ID, primaryKey,
                properties, properties, "b".repeat(64));
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM analysis_context WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_set WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_search_outbox WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM object_change_log");
        jdbcTemplate.update("DELETE FROM object_record WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
    }
}
