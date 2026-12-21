package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.agent.TurnResult;
import com.mgdaas.whartonto.ai.mapper.AiConversationMapper;
import com.mgdaas.whartonto.ai.model.AiChatMessage;
import com.mgdaas.whartonto.ai.model.AiConversation;
import com.mgdaas.whartonto.ai.model.AiConversationMessageView;
import com.mgdaas.whartonto.ai.model.AiConversationSnapshot;
import com.mgdaas.whartonto.ai.model.AiConversationSummary;
import com.mgdaas.whartonto.ai.model.AiMessageSegment;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import com.mgdaas.whartonto.ai.service.AiConversationService;
import com.mgdaas.whartonto.common.error.AppException;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
class AiConversationServiceTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Autowired
    private AiConversationService conversationService;

    @Autowired
    private AiConversationMapper conversationMapper;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void createsConversationAndPersistsTurns() {
        String firstMessage = "x".repeat(60);
        AiConversation conversation = conversationService.getOrCreate(
                PROJECT_ID, UUID.randomUUID(), null, USER_ID, firstMessage);
        assertThat(conversation.getTitle()).isEqualTo("x".repeat(50));

        conversationService.appendTurn(conversation.getId(), "帮我建客户模型",
                new TurnResult("已创建。", List.of(), List.of(), Map.of("totalTokens", 10)));

        List<AiChatMessage> history = conversationService.history(conversation.getId());
        assertThat(history).hasSize(2);
        assertThat(history.get(0).role()).isEqualTo("user");
        assertThat(history.get(1).role()).isEqualTo("assistant");
    }

    @Test
    void listsConversationSummariesInOrderAndScopesThemByProjectAndBranch() {
        UUID branchId = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 2, 1, 9, 0);
        UUID firstId = UUID.randomUUID();
        UUID secondId = UUID.randomUUID();
        insertConversation(firstId, PROJECT_ID, branchId, "First", base, base.plusMinutes(1), null);
        insertConversation(secondId, PROJECT_ID, branchId, "Second", base.plusSeconds(1), base.plusMinutes(2), null);
        insertConversation(UUID.randomUUID(), PROJECT_ID, UUID.randomUUID(), "Other branch", base, base.plusMinutes(3), null);
        insertConversation(UUID.randomUUID(), UUID.randomUUID(), branchId, "Other project", base, base.plusMinutes(4), null);

        List<AiConversationSummary> summaries = conversationService.listConversations(PROJECT_ID, branchId);

        assertThat(summaries)
                .extracting(AiConversationSummary::title)
                .containsExactly("Second", "First");
        assertThat(summaries.getFirst()).satisfies(summary -> {
            assertThat(summary.id()).isEqualTo(secondId);
            assertThat(summary.branchId()).isEqualTo(branchId);
            assertThat(summary.createdAt()).isEqualTo(base.plusSeconds(1));
            assertThat(summary.updatedAt()).isEqualTo(base.plusMinutes(2));
        });
    }

    @Test
    void buildsLatestAndDetailSnapshotsWithOrderedAssistantToolEvents() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 2, 2, 9, 0);
        String toolEventsJson = """
                [{
                  "toolCallId":"create_customer",
                  "type":"object.create",
                  "status":"APPLIED",
                  "message":"Created customer",
                  "change":{"after":{"code":"customer"}},
                  "targetRef":"customer",
                  "errorCode":null
                }]
                """;
        insertConversation(conversationId, PROJECT_ID, branchId, "Customer model", base, base.plusMinutes(3), null);
        insertMessage(conversationId, "user", "Create customer", toolEventsJson, base.plusMinutes(1));
        insertMessage(conversationId, "assistant", "Created.", toolEventsJson, base.plusMinutes(2));

        AiConversationSnapshot snapshot = conversationService.latestConversation(PROJECT_ID, branchId).orElseThrow();

        assertThat(snapshot.conversationId()).isEqualTo(conversationId);
        assertThat(snapshot.title()).isEqualTo("Customer model");
        assertThat(snapshot.updatedAt()).isEqualTo(base.plusMinutes(3));
        assertThat(snapshot.messages())
                .extracting(AiConversationMessageView::role, AiConversationMessageView::content)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("user", "Create customer"),
                        org.assertj.core.groups.Tuple.tuple("assistant", "Created.")
                );
        assertThat(snapshot.messages().getFirst().toolEvents()).isEmpty();
        assertThat(snapshot.messages().getLast().toolEvents()).singleElement().satisfies(event -> {
            assertThat(event.toolCallId()).isEqualTo("create_customer");
            assertThat(event.type()).isEqualTo("object.create");
            assertThat(event.status()).isEqualTo(AiToolStatus.APPLIED);
            assertThat(event.change()).containsKey("after");
        });
        assertThat(conversationService.getConversation(PROJECT_ID, branchId, conversationId)).isEqualTo(snapshot);
    }

    @Test
    void usesEmptyToolEventsForBlankAndMalformedPersistedJson() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 2, 3, 9, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Malformed history", base, base, null);
        insertMessage(conversationId, "assistant", "Blank", "   ", base.plusMinutes(1));
        insertMessage(conversationId, "assistant", "Malformed", "{not-json", base.plusMinutes(2));

        AiConversationSnapshot snapshot = conversationService.getConversation(PROJECT_ID, branchId, conversationId);

        assertThat(snapshot.messages()).allSatisfy(message -> assertThat(message.toolEvents()).isEmpty());
    }

    @Test
    void conversationViewsDefensivelyCopyTheirLists() {
        List<AiToolEvent> sourceEvents = new ArrayList<>();
        AiConversationMessageView message = new AiConversationMessageView("assistant", "Done", sourceEvents);
        sourceEvents.add(AiToolEvent.applied("tool", "object.create", "Done", Map.of(), "object"));

        assertThat(message.toolEvents()).isEmpty();
        assertThrows(UnsupportedOperationException.class,
                () -> message.toolEvents().add(AiToolEvent.failed("tool", "object.create", "Failed", "object", "FAILED")));

        List<AiConversationMessageView> sourceMessages = new ArrayList<>();
        AiConversationSnapshot snapshot = new AiConversationSnapshot(
                UUID.randomUUID(), "Title", LocalDateTime.now(), sourceMessages);
        sourceMessages.add(message);

        assertThat(snapshot.messages()).isEmpty();
        assertThrows(UnsupportedOperationException.class, () -> snapshot.messages().add(message));
    }

    @Test
    void detailLookupIsScopedByProjectBranchAndConversation() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 2, 4, 9, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Scoped", now, now, null);

        assertNotFound(() -> conversationService.getConversation(UUID.randomUUID(), branchId, conversationId));
        assertNotFound(() -> conversationService.getConversation(PROJECT_ID, UUID.randomUUID(), conversationId));
        assertNotFound(() -> conversationService.getConversation(PROJECT_ID, branchId, UUID.randomUUID()));
    }

    @Test
    void renameTrimsTitleUpdatesTimestampAndReloadsSummary() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime originalUpdatedAt = LocalDateTime.of(2020, 1, 1, 9, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Old title",
                originalUpdatedAt.minusMinutes(1), originalUpdatedAt, null);

        AiConversationSummary summary = conversationService.renameConversation(
                PROJECT_ID, conversationId, "  New title  ");

        assertThat(summary.id()).isEqualTo(conversationId);
        assertThat(summary.branchId()).isEqualTo(branchId);
        assertThat(summary.title()).isEqualTo("New title");
        assertThat(summary.updatedAt()).isAfter(originalUpdatedAt);
        assertThat(conversationMapper.findConversationByProject(conversationId, PROJECT_ID)).get()
                .satisfies(reloaded -> {
                    assertThat(reloaded.getTitle()).isEqualTo(summary.title());
                    assertThat(reloaded.getUpdatedAt()).isEqualTo(summary.updatedAt());
                });
    }

    @Test
    void renameRejectsInvalidTitlesAndMissingConversations() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 2, 5, 9, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Original", now, now, null);

        assertInvalidTitle(conversationId, null);
        assertInvalidTitle(conversationId, "   ");
        assertInvalidTitle(conversationId, "x".repeat(201));
        assertNotFound(() -> conversationService.renameConversation(UUID.randomUUID(), conversationId, "No access"));
        assertNotFound(() -> conversationService.renameConversation(PROJECT_ID, UUID.randomUUID(), "Missing"));
    }

    @Test
    void softDeleteExcludesConversationAndRepeatedDeleteIsNotFound() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime now = LocalDateTime.of(2026, 2, 6, 9, 0);
        insertConversation(conversationId, PROJECT_ID, branchId, "Delete me", now, now, null);

        conversationService.deleteConversation(PROJECT_ID, conversationId);

        assertThat(conversationService.listConversations(PROJECT_ID, branchId)).isEmpty();
        assertThat(conversationService.latestConversation(PROJECT_ID, branchId)).isEmpty();
        assertNotFound(() -> conversationService.getConversation(PROJECT_ID, branchId, conversationId));
        assertNotFound(() -> conversationService.deleteConversation(PROJECT_ID, conversationId));
        assertNotFound(() -> conversationService.renameConversation(PROJECT_ID, conversationId, "Still gone"));
    }

    @Test
    void getOrCreateRejectsForeignConversation() {
        UUID branchId = UUID.randomUUID();
        AiConversation conversation = conversationService.getOrCreate(PROJECT_ID, branchId, null, USER_ID, "hi");
        AppException exception = assertThrows(AppException.class, () -> conversationService.getOrCreate(
                PROJECT_ID, UUID.randomUUID(), conversation.getId(), USER_ID, "hi"));
        assertThat(exception.getErrorCode()).isEqualTo("AI_CONVERSATION_NOT_FOUND");
    }

    @Test
    void historyTruncatesToRecentMessagesWithNotice() {
        AiConversation conversation = conversationService.getOrCreate(
                PROJECT_ID, UUID.randomUUID(), null, USER_ID, "长会话");
        for (int i = 0; i < 15; i++) {
            conversationService.appendTurn(conversation.getId(), "消息" + i,
                    new TurnResult("回复" + i, List.of(), List.of(), Map.of()));
        }

        List<AiChatMessage> history = conversationService.history(conversation.getId());

        assertThat(history).hasSizeLessThanOrEqualTo(21);
        assertThat(history.getFirst().content()).contains("已省略");
        assertThat(history.getLast().content()).isEqualTo("回复14");
    }

    @Test
    void mapperOrdersActiveConversationsAndExcludesDeletedRows() {
        UUID branchId = UUID.randomUUID();
        UUID olderId = UUID.randomUUID();
        UUID newestId = UUID.randomUUID();
        UUID deletedId = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 1, 1, 9, 0);
        insertConversation(olderId, PROJECT_ID, branchId, "Older", base, base.plusHours(1), null);
        insertConversation(newestId, PROJECT_ID, branchId, "Newest", base.plusMinutes(1), base.plusHours(2), null);
        insertConversation(deletedId, PROJECT_ID, branchId, "Deleted", base.plusMinutes(2), base.plusHours(3), base.plusHours(4));

        assertThat(conversationMapper.findConversations(PROJECT_ID, branchId))
                .extracting(AiConversation::getTitle)
                .containsExactly("Newest", "Older");
        assertThat(conversationMapper.findLatestConversation(PROJECT_ID, branchId))
                .get()
                .extracting(AiConversation::getTitle)
                .isEqualTo("Newest");
        assertThat(conversationMapper.findConversation(newestId, PROJECT_ID, branchId))
                .get()
                .extracting(AiConversation::getDeletedAt)
                .isNull();
        assertThat(conversationMapper.findConversation(newestId, PROJECT_ID, UUID.randomUUID())).isEmpty();
        assertThat(conversationMapper.findConversation(newestId, UUID.randomUUID(), branchId)).isEmpty();
        assertThat(conversationMapper.findConversation(deletedId, PROJECT_ID, branchId)).isEmpty();
    }

    @Test
    void mapperUsesCreatedAtAndIdAsListOrderTieBreakers() {
        UUID branchId = UUID.randomUUID();
        UUID lowerId = UUID.fromString("20000000-0000-0000-0000-000000000001");
        UUID middleId = UUID.fromString("20000000-0000-0000-0000-000000000002");
        UUID higherId = UUID.fromString("20000000-0000-0000-0000-000000000003");
        LocalDateTime base = LocalDateTime.of(2026, 1, 2, 9, 0);
        LocalDateTime updatedAt = base.plusHours(1);
        insertConversation(lowerId, PROJECT_ID, branchId, "Older created", base, updatedAt, null);
        insertConversation(middleId, PROJECT_ID, branchId, "Lower id", base.plusMinutes(1), updatedAt, null);
        insertConversation(higherId, PROJECT_ID, branchId, "Higher id", base.plusMinutes(1), updatedAt, null);

        assertThat(conversationMapper.findConversations(PROJECT_ID, branchId))
                .extracting(AiConversation::getTitle)
                .containsExactly("Higher id", "Lower id", "Older created");
    }

    @Test
    void mapperMutationsAffectOnlyActiveProjectConversations() {
        UUID branchId = UUID.randomUUID();
        UUID activeId = UUID.randomUUID();
        UUID deletedId = UUID.randomUUID();
        LocalDateTime originalUpdatedAt = LocalDateTime.of(2026, 1, 1, 10, 0);
        insertConversation(activeId, PROJECT_ID, branchId, "Active", originalUpdatedAt, originalUpdatedAt, null);
        insertConversation(deletedId, PROJECT_ID, branchId, "Deleted", originalUpdatedAt, originalUpdatedAt, originalUpdatedAt);

        assertThat(conversationMapper.renameConversation(activeId, UUID.randomUUID(), "Wrong project")).isZero();
        assertThat(conversationMapper.renameConversation(activeId, PROJECT_ID, "Renamed")).isOne();
        assertThat(conversationMapper.findConversation(activeId, PROJECT_ID, branchId))
                .get()
                .satisfies(conversation -> {
                    assertThat(conversation.getTitle()).isEqualTo("Renamed");
                    assertThat(conversation.getUpdatedAt()).isAfter(originalUpdatedAt);
                });
        assertThat(conversationMapper.renameConversation(deletedId, PROJECT_ID, "Still deleted")).isZero();
        assertThat(conversationMapper.touchConversation(activeId)).isOne();
        assertThat(conversationMapper.touchConversation(deletedId)).isZero();
        assertThat(conversationMapper.softDeleteConversation(activeId, UUID.randomUUID())).isZero();
        assertThat(conversationMapper.softDeleteConversation(activeId, PROJECT_ID)).isOne();
        assertThat(conversationMapper.findConversation(activeId, PROJECT_ID, branchId)).isEmpty();
        assertThat(conversationMapper.softDeleteConversation(activeId, PROJECT_ID)).isZero();
        assertThat(conversationMapper.touchConversation(activeId)).isZero();
        assertThat(jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_conversation WHERE id = ? AND deleted_at IS NOT NULL AND updated_at >= deleted_at",
                Integer.class,
                activeId
        )).isOne();
    }

    @Test
    void persistsAndReplaysOrderedTurnSegments() {
        UUID branchId = UUID.randomUUID();
        AiConversation conversation = conversationService.getOrCreate(
                PROJECT_ID, branchId, null, USER_ID, "分段会话");
        AiToolEvent event = AiToolEvent.applied(
                "create_object_type", "object.create", "create_object_type(客户) -> 已写入 diff",
                Map.of("id", "change-1"), "客户");
        conversationService.appendTurn(conversation.getId(), "建客户模型", new TurnResult(
                "我先创建客户对象。客户对象已创建。",
                List.of(event),
                List.of(),
                Map.of(),
                List.of(
                        AiMessageSegment.text("我先创建客户对象。"),
                        AiMessageSegment.tool(event),
                        AiMessageSegment.text("客户对象已创建。")
                )
        ));

        AiConversationSnapshot snapshot = conversationService.getConversation(
                PROJECT_ID, branchId, conversation.getId());

        AiConversationMessageView assistant = snapshot.messages().getLast();
        assertThat(assistant.role()).isEqualTo("assistant");
        assertThat(assistant.segments())
                .extracting(AiMessageSegment::type)
                .containsExactly("text", "tool", "text");
        assertThat(assistant.segments().get(0).text()).isEqualTo("我先创建客户对象。");
        assertThat(assistant.segments().get(1).toolEvent().toolCallId()).isEqualTo("create_object_type");
        assertThat(assistant.segments().get(2).text()).isEqualTo("客户对象已创建。");
    }

    @Test
    void synthesizesSegmentsForLegacyMessagesWithoutPersistedSegments() {
        UUID branchId = UUID.randomUUID();
        UUID conversationId = UUID.randomUUID();
        LocalDateTime base = LocalDateTime.of(2026, 2, 7, 9, 0);
        String toolEventsJson = """
                [{"toolCallId":"create_customer","type":"object.create","status":"APPLIED","message":"Created customer","change":{"after":{"code":"customer"}}}]
                """;
        insertConversation(conversationId, PROJECT_ID, branchId, "Legacy", base, base, null);
        insertMessage(conversationId, "assistant", "Created.", toolEventsJson, base.plusMinutes(1));

        AiConversationSnapshot snapshot = conversationService.getConversation(PROJECT_ID, branchId, conversationId);

        AiConversationMessageView assistant = snapshot.messages().getFirst();
        assertThat(assistant.segments())
                .extracting(AiMessageSegment::type)
                .containsExactly("tool", "text");
        assertThat(assistant.segments().getLast().text()).isEqualTo("Created.");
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
        jdbcTemplate.update(
                """
                        INSERT INTO ai_conversation (
                            id, project_id, branch_id, title, status, created_by, created_at, updated_at, deleted_at
                        ) VALUES (?, ?, ?, ?, 'ACTIVE', ?, ?, ?, ?)
                        """,
                id,
                projectId,
                branchId,
                title,
                USER_ID,
                createdAt,
                updatedAt,
                deletedAt
        );
    }

    private void insertMessage(
            UUID conversationId,
            String role,
            String content,
            String toolEventsJson,
            LocalDateTime createdAt
    ) {
        jdbcTemplate.update(
                """
                        INSERT INTO ai_message (
                            id, conversation_id, role, content, tool_events_json, usage_json, created_at
                        ) VALUES (?, ?, ?, ?, ?, NULL, ?)
                        """,
                UUID.randomUUID(),
                conversationId,
                role,
                content,
                toolEventsJson,
                createdAt
        );
    }

    private void assertInvalidTitle(UUID conversationId, String title) {
        AppException exception = assertThrows(AppException.class,
                () -> conversationService.renameConversation(PROJECT_ID, conversationId, title));
        assertThat(exception.getErrorCode()).isEqualTo("AI_CONVERSATION_TITLE_INVALID");
    }

    private void assertNotFound(org.junit.jupiter.api.function.Executable executable) {
        AppException exception = assertThrows(AppException.class, executable);
        assertThat(exception.getErrorCode()).isEqualTo("AI_CONVERSATION_NOT_FOUND");
    }
}
