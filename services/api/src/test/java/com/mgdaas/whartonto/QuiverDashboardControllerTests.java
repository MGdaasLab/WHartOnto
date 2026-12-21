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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class QuiverDashboardControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OBJECT_TYPE_ID = "87200000-0000-0000-0000-000000000001";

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
                VALUES (?, ?, 'quiver_dash_type', 'Quiver Dash Type', 'customer_id', 'ACTIVE',
                    '00000000-0000-0000-0000-000000000001')
                """, OBJECT_TYPE_ID, PROJECT_ID);
        jdbcTemplate.update("""
                INSERT INTO ontology_property (id, project_id, object_type_id, code, name, data_type, required, sort_order)
                VALUES (RANDOM_UUID(), ?, ?, 'status', 'Status', 'string', false, 1),
                       (RANDOM_UUID(), ?, ?, 'amount', 'Amount', 'number', false, 2)
                """, PROJECT_ID, OBJECT_TYPE_ID, PROJECT_ID, OBJECT_TYPE_ID);
    }

    @AfterEach
    void tearDown() {
        deleteFixtures();
        TestAuth.resetSeededLocalPasswords(jdbcTemplate);
    }

    private static final String BODY = """
            {
              "name":"客户风险雷达",
              "objectTypeId":"%s",
              "visibility":"PRIVATE",
              "params":{
                "objectTypeId":"%s",
                "timeWindow":{"property":"updatedAt","interval":"DAY","range":"30d"},
                "filters":[],
                "threshold":null
              },
              "cards":[
                {"id":"kpi-1","type":"KPI","position":0,"metrics":[{"agg":"COUNT"},{"agg":"SUM","property":"amount"}]},
                {"id":"trend-1","type":"TREND","position":1,"wide":true,"dateProperty":"updatedAt","interval":"DAY","metric":{"agg":"COUNT"}},
                {"id":"breakdown-1","type":"BREAKDOWN","position":2,"dimension":"status","metric":{"agg":"COUNT"}},
                {"id":"matrix-1","type":"SOURCE_MATRIX","position":3}
              ]
            }
            """.formatted(OBJECT_TYPE_ID, OBJECT_TYPE_ID);

    @Test
    void savesListsOpensUpdatesAndDeletesDashboards() throws Exception {
        var analyst = TestAuth.session(mockMvc, "analyst", "viewer123");

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY)
                        .cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("客户风险雷达"))
                .andExpect(jsonPath("$.data.version").value(1))
                .andExpect(jsonPath("$.data.cards.length()").value(4))
                .andReturn().getResponse().getContentAsString();
        String dashboardId = JsonPath.read(created, "$.data.id");

        mockMvc.perform(get("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1));

        mockMvc.perform(get("/api/v1/projects/{projectId}/quiver-dashboards/{id}", PROJECT_ID, dashboardId)
                        .cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.params.timeWindow.range").value("30d"));

        // update with correct version bumps to 2
        mockMvc.perform(put("/api/v1/projects/{projectId}/quiver-dashboards/{id}", PROJECT_ID, dashboardId)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"name\":\"客户风险雷达\"", "\"name\":\"客户风险雷达 v2\"")
                                .replaceFirst("\\}\n$", ",\"version\":1}"))
                        .cookie(analyst))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.name").value("客户风险雷达 v2"))
                .andExpect(jsonPath("$.data.version").value(2));

        // stale version conflicts
        mockMvc.perform(put("/api/v1/projects/{projectId}/quiver-dashboards/{id}", PROJECT_ID, dashboardId)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replaceFirst("\\}\n$", ",\"version\":1}"))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("QUIVER_DASHBOARD_VERSION_CONFLICT"));

        // duplicate name rejected (the surviving row was renamed to 客户风险雷达 v2 above)
        mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"name\":\"客户风险雷达\"", "\"name\":\"客户风险雷达 v2\""))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("QUIVER_DASHBOARD_NAME_EXISTS"));

        mockMvc.perform(delete("/api/v1/projects/{projectId}/quiver-dashboards/{id}", PROJECT_ID, dashboardId)
                        .with(csrf())
                        .cookie(analyst))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/v1/projects/{projectId}/quiver-dashboards/{id}", PROJECT_ID, dashboardId)
                        .cookie(analyst))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("QUIVER_DASHBOARD_NOT_FOUND"));
    }

    @Test
    void rejectsInvalidCardConfigurations() throws Exception {
        var analyst = TestAuth.session(mockMvc, "analyst", "viewer123");

        // BREAKDOWN dimension must be a declared string/enum/boolean property
        mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"dimension\":\"status\"", "\"dimension\":\"amount\""))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CARD_CONFIG_INVALID"));

        // TREND dateProperty must be updatedAt/createdAt or a date property
        mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"dateProperty\":\"updatedAt\"", "\"dateProperty\":\"status\""))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CARD_CONFIG_INVALID"));

        // KPI SUM metric must reference a numeric property
        mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("{\"agg\":\"SUM\",\"property\":\"amount\"}", "{\"agg\":\"SUM\",\"property\":\"status\"}"))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CARD_CONFIG_INVALID"));

        // unknown card type rejected
        mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"type\":\"SOURCE_MATRIX\"", "\"type\":\"PIE\""))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("ANALYSIS_CARD_CONFIG_INVALID"));
    }

    @Test
    void rejectsUpdateRenamingToAnotherOwnersExistingName() throws Exception {
        var analyst = TestAuth.session(mockMvc, "analyst", "viewer123");

        String created = mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY)
                        .cookie(analyst))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String dashboardId = JsonPath.read(created, "$.data.id");

        mockMvc.perform(post("/api/v1/projects/{projectId}/quiver-dashboards", PROJECT_ID)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"name\":\"客户风险雷达\"", "\"name\":\"第二看板\""))
                        .cookie(analyst))
                .andExpect(status().isOk());

        // renaming the first dashboard onto the second's name trips the unique key
        mockMvc.perform(put("/api/v1/projects/{projectId}/quiver-dashboards/{id}", PROJECT_ID, dashboardId)
                        .with(csrf())
                        .contentType("application/json")
                        .content(BODY.replace("\"name\":\"客户风险雷达\"", "\"name\":\"第二看板\"")
                                .replaceFirst("\\}\n$", ",\"version\":1}"))
                        .cookie(analyst))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("QUIVER_DASHBOARD_NAME_EXISTS"));
    }

    private void deleteFixtures() {
        jdbcTemplate.update("DELETE FROM quiver_dashboard WHERE project_id = ?", PROJECT_ID);
        jdbcTemplate.update("DELETE FROM ontology_property WHERE object_type_id = ?", OBJECT_TYPE_ID);
        jdbcTemplate.update("DELETE FROM ontology_object_type WHERE id = ?", OBJECT_TYPE_ID);
    }
}
