package com.mgdaas.whartonto;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class RbacControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String ADMIN_MEMBER_ID = "11000000-0000-0000-0000-000000000001";
    private static final String EDITOR_ID = "00000000-0000-0000-0000-000000000003";
    private static final String OUTSIDER_ID = "00000000-0000-0000-0000-000000000004";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedRbacUsers() {
        jdbcTemplate.update("DELETE FROM project_member WHERE user_id IN (?, ?)", EDITOR_ID, OUTSIDER_ID);
        jdbcTemplate.update("DELETE FROM auth_session_audit WHERE user_id IN (?, ?)", EDITOR_ID, OUTSIDER_ID);
        jdbcTemplate.update("DELETE FROM user_account WHERE id IN (?, ?)", EDITOR_ID, OUTSIDER_ID);
        jdbcTemplate.update(
                "INSERT INTO user_account (id, username, display_name, email, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
                EDITOR_ID,
                "editor",
                "Ontology Editor",
                "editor@whartonto.local"
        );
        jdbcTemplate.update(
                "INSERT INTO user_account (id, username, display_name, email, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
                OUTSIDER_ID,
                "outsider",
                "Outside User",
                "outsider@whartonto.local"
        );
        TestAuth.setLocalPassword(jdbcTemplate, "editor", "editor");
        TestAuth.setLocalPassword(jdbcTemplate, "outsider", "outsider");
        jdbcTemplate.update(
                "INSERT INTO project_member (id, project_id, user_id, role) VALUES (?, ?, ?, ?)",
                "11000000-0000-0000-0000-000000000005",
                PROJECT_ID,
                EDITOR_ID,
                "ONTOLOGY_EDITOR"
        );
    }

    @Test
    void loginReturnsProjectRoleAndPermissions() throws Exception {
        mockMvc.perform(post("/api/v1/auth/session")
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"admin\",\"password\":\"admin\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.projects[0].role").value("PROJECT_ADMIN"))
                .andExpect(jsonPath("$.data.projects[0].permissions", hasItem("MEMBER_MANAGE")))
                .andExpect(jsonPath("$.data.projects[0].permissions", hasItem("ONTOLOGY_PUBLISH")));
    }

    @Test
    void ontologyEditorCanEditButCannotManageMembersDataPermissionsOrReview() throws Exception {
        var editorToken = TestAuth.session(mockMvc, "editor", "editor");
        String objectBody = "{\"code\":\"editor_object\",\"name\":\"Editor Object\",\"description\":\"\",\"primaryKeyProperty\":\"id\"}";

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(editorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(objectBody))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.code").value("editor_object"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/members", PROJECT_ID)
                        .with(csrf())
                        .cookie(editorToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"outsider\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/projects/{projectId}/data-permissions/marking-rules", PROJECT_ID)
                        .with(csrf())
                        .cookie(editorToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        String proposalId = createSubmittedProposal(editorToken);
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/approve", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(editorToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void viewerAndAnalystCannotWriteOntology() throws Exception {
        var analystToken = TestAuth.session(mockMvc, "analyst", "analyst");
        String body = "{\"code\":\"analyst_object\",\"name\":\"Analyst Object\",\"description\":\"\",\"primaryKeyProperty\":\"id\"}";

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/object-types", "10000000-0000-0000-0000-000000000002")
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void nonMemberCannotReadProjectScopedApis() throws Exception {
        var outsiderToken = TestAuth.session(mockMvc, "outsider", "outsider");

        mockMvc.perform(get("/api/v1/projects/{projectId}/ontology/object-types", PROJECT_ID)
                        .with(csrf())
                        .cookie(outsiderToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    @Test
    void lastProjectAdminCannotBeDemotedOrRemoved() throws Exception {
        var adminToken = TestAuth.adminSession(mockMvc);

        mockMvc.perform(patch("/api/v1/projects/{projectId}/members/{memberId}", PROJECT_ID, ADMIN_MEMBER_ID)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"role\":\"VIEWER\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_LAST_ADMIN"));

        mockMvc.perform(delete("/api/v1/projects/{projectId}/members/{memberId}", PROJECT_ID, ADMIN_MEMBER_ID)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_LAST_ADMIN"));
    }

    @Test
    void viewerProjectSummaryDoesNotExposeWritePermissions() throws Exception {
        mockMvc.perform(get("/api/v1/auth/me")
                        .with(csrf())
                        .cookie(TestAuth.session(mockMvc, "analyst", "analyst")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.projects[?(@.id == '10000000-0000-0000-0000-000000000002')].role", hasItem("VIEWER")))
                .andExpect(jsonPath("$.data.projects[?(@.id == '10000000-0000-0000-0000-000000000002')].permissions[*]", not(hasItem("ONTOLOGY_EDIT"))));
    }

    private String createSubmittedProposal(jakarta.servlet.http.Cookie token) throws Exception {
        String response = mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals", PROJECT_ID)
                        .with(csrf())
                        .cookie(token)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Editor Proposal\",\"description\":\"RBAC\",\"diffJson\":\"{}\"}"))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
        String proposalId = response.replaceFirst("(?s).*\"id\":\"([^\"]+)\".*", "$1");
        mockMvc.perform(post("/api/v1/projects/{projectId}/ontology/proposals/{proposalId}/submit", PROJECT_ID, proposalId)
                        .with(csrf())
                        .cookie(token))
                .andExpect(status().isOk());
        return proposalId;
    }
}
