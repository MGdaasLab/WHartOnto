package com.mgdaas.whartonto;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class ProjectControllerTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void listProjectsReturnsSeedProjects() throws Exception {
        mockMvc.perform(get("/api/v1/projects")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data.length()", greaterThanOrEqualTo(2)));
    }

    @Test
    void listMembersReturnsProjectMembers() throws Exception {
        mockMvc.perform(get("/api/v1/projects/10000000-0000-0000-0000-000000000001/members")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].role").exists());
    }

    @Test
    void addMemberAcceptsUsername() throws Exception {
        jdbcTemplate.update("DELETE FROM project_member WHERE user_id = ?", "00000000-0000-0000-0000-000000000901");
        jdbcTemplate.update("DELETE FROM user_account WHERE id = ?", "00000000-0000-0000-0000-000000000901");
        jdbcTemplate.update(
                "INSERT INTO user_account (id, username, display_name, email, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
                "00000000-0000-0000-0000-000000000901",
                "newanalyst",
                "New Analyst",
                "newanalyst@whartonto.local"
        );

        mockMvc.perform(post("/api/v1/projects/10000000-0000-0000-0000-000000000001/members")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"newanalyst\",\"role\":\"VIEWER\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.username == 'newanalyst')].role").value("VIEWER"));
    }

    @Test
    void switchProjectRecordsAuditEvent() throws Exception {
        mockMvc.perform(post("/api/v1/projects/10000000-0000-0000-0000-000000000001/switch")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        mockMvc.perform(get("/api/v1/projects/10000000-0000-0000-0000-000000000001/audit-events")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].eventType").value("PROJECT_SWITCHED"));
    }

    @Test
    void projectAdminUpdatesProjectDetails() throws Exception {
        String code = "settings-edit-test";
        String nextCode = "settings-edit-next";
        jdbcTemplate.update("DELETE FROM project WHERE code IN (?, ?)", code, nextCode);

        String projectId = null;
        try {
            mockMvc.perform(post("/api/v1/projects")
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("{\"code\":\"" + code + "\",\"name\":\"待编辑项目\"}"))
                    .andExpect(status().isOk());

            projectId = jdbcTemplate.queryForObject("SELECT id::text FROM project WHERE code = ?", String.class, code);
            String body = """
                    {
                      "code": "%s",
                      "name": "已编辑项目",
                      "description": "项目设置页更新"
                    }
                    """.formatted(nextCode);

                    mockMvc.perform(patch("/api/v1/projects/" + projectId)
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(body))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.code").value(nextCode))
                    .andExpect(jsonPath("$.data.name").value("已编辑项目"))
                    .andExpect(jsonPath("$.data.description").value("项目设置页更新"));

            mockMvc.perform(get("/api/v1/projects/" + projectId + "/audit-events")
                            .with(csrf())
                            .cookie(TestAuth.adminSession(mockMvc)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data[0].eventType").value("PROJECT_UPDATED"));
        } finally {
            if (projectId != null) {
                jdbcTemplate.update("DELETE FROM project WHERE id = ?::uuid", projectId);
            } else {
                jdbcTemplate.update("DELETE FROM project WHERE code IN (?, ?)", code, nextCode);
            }
        }
    }

    @Test
    void updateProjectRejectsDuplicateCode() throws Exception {
        String code = "settings-duplicate-test";
        jdbcTemplate.update("DELETE FROM project WHERE code = ?", code);

        mockMvc.perform(post("/api/v1/projects")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"重复校验项目\"}"))
                .andExpect(status().isOk());

        String projectId = jdbcTemplate.queryForObject("SELECT id::text FROM project WHERE code = ?", String.class, code);

        mockMvc.perform(patch("/api/v1/projects/" + projectId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"general-ops\",\"name\":\"重复编码\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_CODE_EXISTS"));
    }

    @Test
    void projectAdminSoftDeletesProjectAndStaleAccessIsRejected() throws Exception {
        String code = "settings-delete-test";
        jdbcTemplate.update("DELETE FROM project WHERE code = ?", code);

        mockMvc.perform(post("/api/v1/projects")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"code\":\"" + code + "\",\"name\":\"待删除项目\"}"))
                .andExpect(status().isOk());

        String projectId = jdbcTemplate.queryForObject("SELECT id::text FROM project WHERE code = ?", String.class, code);

        mockMvc.perform(delete("/api/v1/projects/" + projectId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true));

        String status = jdbcTemplate.queryForObject("SELECT status FROM project WHERE id = ?::uuid", String.class, projectId);
        org.assertj.core.api.Assertions.assertThat(status).isEqualTo("DELETED");

        mockMvc.perform(get("/api/v1/projects")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[?(@.code == 'settings-delete-test')]").isEmpty());

        mockMvc.perform(get("/api/v1/projects/" + projectId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_NOT_FOUND"));
    }

    @Test
    void createProjectRejectsDuplicateCode() throws Exception {
        String body = "{\"code\":\"general-ops\",\"name\":\"重复项目\"}";
        mockMvc.perform(post("/api/v1/projects")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_CODE_EXISTS"));
    }
}
