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

import java.util.UUID;

import static org.hamcrest.Matchers.greaterThanOrEqualTo;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AgentRunControllerTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final String OUTSIDER_ID = "00000000-0000-0000-0000-000000000004";

    @Autowired
    private MockMvc mockMvc;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    @BeforeEach
    void seedOutsider() {
        jdbcTemplate.update("DELETE FROM project_member WHERE user_id = ?", OUTSIDER_ID);
        jdbcTemplate.update("DELETE FROM auth_session_audit WHERE user_id = ?", OUTSIDER_ID);
        jdbcTemplate.update("DELETE FROM user_account WHERE id = ?", OUTSIDER_ID);
        jdbcTemplate.update(
                "INSERT INTO user_account (id, username, display_name, email, status) VALUES (?, ?, ?, ?, 'ACTIVE')",
                OUTSIDER_ID, "runoutsider", "Run Outsider", "runoutsider@whartonto.local");
        TestAuth.setLocalPassword(jdbcTemplate, "runoutsider", "runoutsider");
    }

    @Test
    void listsAvailableSkillsForSlashPicker() throws Exception {
        mockMvc.perform(get("/api/v1/projects/{p}/ai/skills", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].key").value("ontology-analysis"))
                .andExpect(jsonPath("$.data[0].name").value("Ontology Analysis"))
                .andExpect(jsonPath("$.data[0].description").isNotEmpty())
                .andExpect(jsonPath("$.data[1].key").value("ontology-modeling"));
    }

    @Test
    void createsRunsAndStreamsEventsOrderedBySequence() throws Exception {
        String runId = createRun();
        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}/events", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].sequence").value(1))
                .andExpect(jsonPath("$.data[0].type").value("run_started"))
                .andExpect(jsonPath("$.data[0].payload").isNotEmpty());

        // afterSequence 增量拉取：跳过已消费事件后应返回空列表
        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}/events", PROJECT_ID, runId)
                        .param("afterSequence", "1")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
    }

    @Test
    void unknownRunIsNotFound() throws Exception {
        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}", PROJECT_ID, UUID.randomUUID())
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_RUN_NOT_FOUND"));
    }

    @Test
    void cancelsRunThroughApi() throws Exception {
        String runId = createRun();
        mockMvc.perform(post("/api/v1/projects/{p}/ai/runs/{runId}/cancel", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.run.status").value("CANCELLED"));
    }

    @Test
    void listsProjectRunsNewestFirstWithDefaultLimit() throws Exception {
        String olderRunId = createRun();
        String newerRunId = createRun();

        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()", greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.data[0].id").value(newerRunId))
                .andExpect(jsonPath("$.data[0].status").value("RUNNING"))
                .andExpect(jsonPath("$.data[0].skillKey").value("ontology-modeling"))
                .andExpect(jsonPath("$.data[0].executionMode").value("CONFIRMATION"))
                .andExpect(jsonPath("$.data[0].scenario").value("modeling"))
                .andExpect(jsonPath("$.data[0].createdAt").exists())
                .andExpect(jsonPath("$.data[1].id").value(olderRunId));

        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs", PROJECT_ID)
                        .param("limit", "1")
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(newerRunId));
    }

    @Test
    void runDetailEmbedsRunRecordAndInvocationLites() throws Exception {
        String runId = createRun();
        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.run.id").value(runId))
                .andExpect(jsonPath("$.data.run.status").value("RUNNING"))
                .andExpect(jsonPath("$.data.run.skillKey").value("ontology-modeling"))
                .andExpect(jsonPath("$.data.invocations").isArray())
                .andExpect(jsonPath("$.data.invocations").isEmpty());
    }

    @Test
    void nonMemberWithoutAiConfigReadGetsForbiddenOnAllRoutes() throws Exception {
        String runId = createRun();
        var outsider = TestAuth.session(mockMvc, "runoutsider", "runoutsider");

        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}/events", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs", PROJECT_ID)
                        .with(csrf())
                        .cookie(outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        // 权限校验先于 run 状态校验：非成员 approve 一律 403，不泄露 run/invocation 存在性
        mockMvc.perform(post("/api/v1/projects/{p}/ai/runs/{runId}/approvals/{invocationId}",
                        PROJECT_ID, runId, UUID.randomUUID())
                        .with(csrf())
                        .cookie(outsider)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\":true,\"expectedArgsHash\":\"deadbeef\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));

        // 非成员 cancel 必须 403 且不产生副作用：run 仍为 RUNNING，事件流无 run_status_changed
        mockMvc.perform(post("/api/v1/projects/{p}/ai/runs/{runId}/cancel", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(outsider))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(get("/api/v1/projects/{p}/ai/runs/{runId}", PROJECT_ID, runId)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.run.status").value("RUNNING"));
    }

    @Test
    void approvalOnRunningRunMapsStatusConflictToBadRequest() throws Exception {
        String runId = createRun();
        mockMvc.perform(post("/api/v1/projects/{p}/ai/runs/{runId}/approvals/{invocationId}",
                        PROJECT_ID, runId, UUID.randomUUID())
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"approved\":true,\"expectedArgsHash\":\"deadbeef\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_RUN_NOT_WAITING_APPROVAL"));
    }

    @Test
    void createRejectsUnknownScenarioWithBadRequest() throws Exception {
        // I-1 判别：未知 scenario 必须在 create 即 400 拒绝——否则 run 建成后无人认领，成 RUNNING 僵尸
        mockMvc.perform(post("/api/v1/projects/{p}/ai/runs", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenario\":\"bogus\",\"skillKey\":\"ontology-modeling\",\"executionMode\":\"CONFIRMATION\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_SCENARIO_INVALID"));
    }

    @Test
    void autoInScopeCreateIsHttp403ForMemberWithoutAiConfigManage() throws Exception {
        // HTTP 级判别：analyst 是项目成员（ANALYST 角色：有 AI_CONFIG_READ 无 AI_CONFIG_MANAGE，
        // 见 ProjectPermissionPolicy.ANALYST_PERMISSIONS），以真实登录会话 POST create
        // executionMode=AUTO_IN_SCOPE → 403 AI_RUN_MODE_FORBIDDEN——锁住服务层错误码到
        // HTTP 403 的映射（GlobalExceptionHandler），而非泄漏为 400/500 或 PROJECT_FORBIDDEN 基线
        var analyst = TestAuth.session(mockMvc, "analyst", "analyst");
        mockMvc.perform(post("/api/v1/projects/{p}/ai/runs", PROJECT_ID)
                        .with(csrf())
                        .cookie(analyst)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scenario\":\"modeling\",\"skillKey\":\"ontology-modeling\",\"executionMode\":\"AUTO_IN_SCOPE\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("AI_RUN_MODE_FORBIDDEN"));
    }

    private String createRun() throws Exception {
        String body = "{\"scenario\":\"modeling\",\"skillKey\":\"ontology-modeling\",\"executionMode\":\"CONFIRMATION\"}";
        String response = mockMvc.perform(post("/api/v1/projects/{p}/ai/runs", PROJECT_ID)
                        .with(csrf())
                        .cookie(TestAuth.adminSession(mockMvc))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.runId").exists())
                .andExpect(jsonPath("$.data.status").value("RUNNING"))
                .andExpect(jsonPath("$.data.skillKey").value("ontology-modeling"))
                .andExpect(jsonPath("$.data.executionMode").value("CONFIRMATION"))
                .andReturn().getResponse().getContentAsString();
        return response.replaceFirst("(?s).*\"runId\":\"([^\"]+)\".*", "$1");
    }
}
