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

import java.time.LocalDateTime;
import java.util.UUID;

import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AiConversationControllerTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final UUID ADMIN_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final String BASE_PATH = "/api/v1/projects/{projectId}/ai/modeling/conversations";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private jakarta.servlet.http.Cookie adminToken;

    @BeforeEach
    void resetConversations() throws Exception {
        jdbcTemplate.update("DELETE FROM ai_message");
        jdbcTemplate.update("DELETE FROM ai_conversation");
        adminToken = TestAuth.adminSession(mockMvc);
    }

    @Test
    void listsBranchConversationsNewestFirstWithSummaryFields() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID olderId = UUID.randomUUID();
        UUID newestId = UUID.randomUUID();
        LocalDateTime olderCreatedAt = LocalDateTime.of(2026, 7, 13, 8, 0);
        LocalDateTime olderUpdatedAt = LocalDateTime.of(2026, 7, 13, 9, 0);
        LocalDateTime newestCreatedAt = LocalDateTime.of(2026, 7, 13, 10, 0);
        LocalDateTime newestUpdatedAt = LocalDateTime.of(2026, 7, 13, 11, 0);
        insertConversation(olderId, PROJECT_ID, branchId, "Older", olderCreatedAt, olderUpdatedAt, null);
        insertConversation(newestId, PROJECT_ID, branchId, "Newest", newestCreatedAt, newestUpdatedAt, null);
        insertConversation(UUID.randomUUID(), PROJECT_ID, UUID.randomUUID(), "Other branch", newestCreatedAt, newestUpdatedAt, null);

        mockMvc.perform(get(BASE_PATH, PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].id").value(newestId.toString()))
                .andExpect(jsonPath("$.data[0].branchId").value(branchId.toString()))
                .andExpect(jsonPath("$.data[0].title").value("Newest"))
                .andExpect(jsonPath("$.data[0].createdAt").value("2026-07-13T10:00:00"))
                .andExpect(jsonPath("$.data[0].updatedAt").value("2026-07-13T11:00:00"))
                .andExpect(jsonPath("$.data[1].id").value(olderId.toString()))
                .andExpect(jsonPath("$.data[1].title").value("Older"));
    }

    @Test
    void listDoesNotExposeSameBranchConversationFromAnotherProject() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID projectConversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 11, 30);
        insertConversation(projectConversationId, PROJECT_ID, branchId, "Project conversation", now, now, null);
        insertConversation(UUID.randomUUID(), OTHER_PROJECT_ID, branchId, "Other project", now, now.plusMinutes(1), null);

        mockMvc.perform(get(BASE_PATH, PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].id").value(projectConversationId.toString()))
                .andExpect(jsonPath("$.data[0].title").value("Project conversation"));
    }

    @Test
    void returnsConversationDetailWithTitleTimestampMessagesAndToolEvents() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime updatedAt = LocalDateTime.of(2026, 7, 13, 12, 30);
        insertConversation(
                conversationId,
                PROJECT_ID,
                branchId,
                "Customer model",
                updatedAt.minusHours(1),
                updatedAt,
                null
        );
        insertMessage(conversationId, "user", "Create a customer", null, updatedAt.minusMinutes(2));
        insertMessage(conversationId, "assistant", "Customer created", """
                [{
                  "toolCallId":"create_object_type",
                  "type":"object.create",
                  "status":"APPLIED",
                  "message":"Done",
                  "change":{"after":{"code":"customer"}},
                  "targetRef":"customer",
                  "errorCode":null
                }]
                """, updatedAt.minusMinutes(1));

        mockMvc.perform(get(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").value(conversationId.toString()))
                .andExpect(jsonPath("$.data.title").value("Customer model"))
                .andExpect(jsonPath("$.data.updatedAt").value("2026-07-13T12:30:00"))
                .andExpect(jsonPath("$.data.messages.length()").value(2))
                .andExpect(jsonPath("$.data.messages[0].role").value("user"))
                .andExpect(jsonPath("$.data.messages[0].content").value("Create a customer"))
                .andExpect(jsonPath("$.data.messages[0].toolEvents").isEmpty())
                .andExpect(jsonPath("$.data.messages[1].role").value("assistant"))
                .andExpect(jsonPath("$.data.messages[1].toolEvents[0].toolCallId").value("create_object_type"))
                .andExpect(jsonPath("$.data.messages[1].toolEvents[0].type").value("object.create"))
                .andExpect(jsonPath("$.data.messages[1].toolEvents[0].change.after.code").value("customer"));
    }

    @Test
    void detailDoesNotExposeConversationFromAnotherBranchInTheSameProject() throws Exception {
        UUID conversationBranchId = UUID.randomUUID();
        UUID requestedBranchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 12, 45);
        insertConversation(conversationId, PROJECT_ID, conversationBranchId, "Other branch", now, now, null);

        mockMvc.perform(get(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .param("branchId", requestedBranchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_NOT_FOUND"));
    }

    @Test
    void keepsLatestEndpointCompatibleAndReturnsNullWhenNoConversationExists() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID latestId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 13, 0);
        insertConversation(UUID.randomUUID(), PROJECT_ID, branchId, "Older", now.minusHours(2), now.minusHours(1), null);
        insertConversation(latestId, PROJECT_ID, branchId, "Latest", now.minusMinutes(30), now, null);

        mockMvc.perform(get(BASE_PATH + "/latest", PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.conversationId").value(latestId.toString()))
                .andExpect(jsonPath("$.data.title").value("Latest"))
                .andExpect(jsonPath("$.data.messages").isEmpty());

        jdbcTemplate.update("DELETE FROM ai_conversation");

        mockMvc.perform(get(BASE_PATH + "/latest", PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());
    }

    @Test
    void patchTrimsTitleAndReturnsRefreshedSummary() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime originalUpdatedAt = LocalDateTime.of(2025, 1, 1, 0, 0);
        insertConversation(
                conversationId,
                PROJECT_ID,
                branchId,
                "Old title",
                originalUpdatedAt.minusHours(1),
                originalUpdatedAt,
                null
        );

        mockMvc.perform(patch(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"  Renamed conversation  \"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.id").value(conversationId.toString()))
                .andExpect(jsonPath("$.data.branchId").value(branchId.toString()))
                .andExpect(jsonPath("$.data.title").value("Renamed conversation"))
                .andExpect(jsonPath("$.data.updatedAt").exists());

        String title = jdbcTemplate.queryForObject(
                "SELECT title FROM ai_conversation WHERE id = ?",
                String.class,
                conversationId
        );
        LocalDateTime refreshedUpdatedAt = jdbcTemplate.queryForObject(
                "SELECT updated_at FROM ai_conversation WHERE id = ?",
                LocalDateTime.class,
                conversationId
        );
        assertThat(title).isEqualTo("Renamed conversation");
        assertThat(refreshedUpdatedAt).isAfter(originalUpdatedAt);
    }

    @Test
    void deleteSoftDeletesAndRemovesConversationFromAllReads() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 14, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Delete me", now.minusHours(1), now, null);

        mockMvc.perform(delete(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.success").value(true))
                .andExpect(jsonPath("$.data").doesNotExist());

        LocalDateTime deletedAt = jdbcTemplate.queryForObject(
                "SELECT deleted_at FROM ai_conversation WHERE id = ?",
                LocalDateTime.class,
                conversationId
        );
        assertThat(deletedAt).isNotNull();

        mockMvc.perform(get(BASE_PATH, PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").isEmpty());
        mockMvc.perform(get(BASE_PATH + "/latest", PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").doesNotExist());
        mockMvc.perform(get(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_NOT_FOUND"));
    }

    @Test
    void missingCrossProjectAndDeletedIdsReturnNotFound() throws Exception {
        UUID branchId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 15, 0);
        UUID missingId = UUID.randomUUID();
        UUID crossProjectId = UUID.randomUUID();
        UUID deletedId = UUID.randomUUID();
        insertConversation(crossProjectId, OTHER_PROJECT_ID, branchId, "Other project", now, now, null);
        insertConversation(deletedId, PROJECT_ID, branchId, "Deleted", now, now, now.plusMinutes(1));

        assertManagementIdNotFound(branchId, missingId);
        assertManagementIdNotFound(branchId, crossProjectId);
        assertManagementIdNotFound(branchId, deletedId);
    }

    @Test
    void rejectsBlankAndOverlongTitlesWithLifecycleErrorCode() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 16, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Original", now, now, null);

        assertInvalidTitle(conversationId, "   ");
        assertInvalidTitle(conversationId, "x".repeat(201));
    }

    @Test
    void analystWithoutOntologyEditCannotUseAnyConversationRoute() throws Exception {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 7, 13, 17, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Protected", now, now, null);
        var analystToken = TestAuth.session(mockMvc, "analyst", "analyst");

        mockMvc.perform(get(BASE_PATH, PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(get(BASE_PATH + "/latest", PROJECT_ID)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(get(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(patch(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(analystToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Forbidden\"}"))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
        mockMvc.perform(delete(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(analystToken))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PROJECT_FORBIDDEN"));
    }

    private void assertManagementIdNotFound(UUID branchId, UUID conversationId) throws Exception {
        mockMvc.perform(get(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .param("branchId", branchId.toString())
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_NOT_FOUND"));
        mockMvc.perform(patch(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Still missing\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_NOT_FOUND"));
        mockMvc.perform(delete(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(adminToken))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_NOT_FOUND"));
    }

    private void assertInvalidTitle(UUID conversationId, String title) throws Exception {
        mockMvc.perform(patch(BASE_PATH + "/{conversationId}", PROJECT_ID, conversationId)
                        .with(csrf())
                        .cookie(adminToken)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"" + title + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("AI_CONVERSATION_TITLE_INVALID"));
    }

    private void insertConversation(
            UUID id,
            UUID projectId,
            UUID branchId,
            String title,
            LocalDateTime createdAt,
            LocalDateTime updatedAt,
            LocalDateTime deletedAt
    ) {
        jdbcTemplate.update("""
                INSERT INTO ai_conversation (
                    id, project_id, branch_id, title, status, created_by, created_at, updated_at, deleted_at
                ) VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?)
                """, id, projectId, branchId, title, ADMIN_ID, createdAt, updatedAt, deletedAt);
    }

    private void insertMessage(
            UUID conversationId,
            String role,
            String content,
            String toolEventsJson,
            LocalDateTime createdAt
    ) {
        jdbcTemplate.update("""
                INSERT INTO ai_message (
                    id, conversation_id, role, content, tool_events_json, usage_json, created_at
                ) VALUES (?, ?, ?, ?, ?, NULL, ?)
                """, UUID.randomUUID(), conversationId, role, content, toolEventsJson, createdAt);
    }
}
