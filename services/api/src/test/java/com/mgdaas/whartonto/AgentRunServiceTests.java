package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.service.AgentRunService;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.SpyBean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.reset;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestHarnessToolsConfig.class)
class AgentRunServiceTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final UUID OTHER_PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000002");
    private static final CurrentUser ADMIN = new CurrentUser(
            UUID.fromString("00000000-0000-0000-0000-000000000001"), "admin", "Admin", "a@t.cn", 0);
    // data.sql 种子：ANALYST 角色，有 AI_CONFIG_READ 无 AI_CONFIG_MANAGE
    private static final CurrentUser ANALYST = new CurrentUser(
            UUID.fromString("00000000-0000-0000-0000-000000000002"), "analyst", "Analyst", "a@t.cn", 0);
    private static final String OUTSIDER_ID = "00000000-0000-0000-0000-000000000004";
    private static final CurrentUser OUTSIDER = new CurrentUser(
            UUID.fromString(OUTSIDER_ID), "runoutsider", "Run Outsider", "runoutsider@whartonto.local", 0);

    @Autowired
    private AgentRunService runService;
    // spy 包装真实 MyBatis 代理：仅在本测试类内对指定调用点打桩制造故障，其余走真实 SQL
    @SpyBean
    private AgentRunMapper mapper;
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
    }

    @AfterEach
    void clearContext() {
        CurrentUserContext.clear();
        reset(mapper);
    }

    @Test
    void createsRunThroughStatusMachineAndRecordsStartedEvent() {
        CurrentUserContext.set(ADMIN);
        AgentRun run = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        assertThat(run.status()).isEqualTo("RUNNING");
        assertThat(mapper.findEvents(run.id(), PROJECT_ID, 0))
                .extracting(event -> event.eventType())
                .containsExactly("run_started");
    }

    @Test
    void rejectsUnknownSkillAndInvalidMode() {
        CurrentUserContext.set(ADMIN);
        assertThat(assertThrows(AppException.class,
                () -> runService.create(PROJECT_ID, "modeling", "no-such-skill", "CONFIRMATION", null))
                .getErrorCode()).isEqualTo("AI_SKILL_NOT_FOUND");
        assertThat(assertThrows(AppException.class,
                () -> runService.create(PROJECT_ID, "modeling", "ontology-modeling", "WHATEVER", null))
                .getErrorCode()).isEqualTo("AI_RUN_MODE_INVALID");
    }

    @Test
    void scopesRunLookupByProject() {
        CurrentUserContext.set(ADMIN);
        AgentRun run = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        // 读路径先做 AI_CONFIG_READ 校验：用 admin 有权限的真实其他项目隔离 run 查找范围
        assertThat(assertThrows(AppException.class, () -> runService.get(OTHER_PROJECT_ID, run.id()))
                .getErrorCode()).isEqualTo("AI_RUN_NOT_FOUND");
    }

    @Test
    void cancelsRunningRunButNotCompleted() {
        CurrentUserContext.set(ADMIN);
        AgentRun run = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        assertThat(runService.cancel(PROJECT_ID, run.id()).status()).isEqualTo("CANCELLED");
        assertThat(assertThrows(AppException.class, () -> runService.cancel(PROJECT_ID, run.id()))
                .getErrorCode()).isEqualTo("AI_RUN_STATUS_CONFLICT");
    }

    @Test
    void eventsAreFilterableByAfterSequence() {
        CurrentUserContext.set(ADMIN);
        AgentRun run = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        runService.invokeTool(PROJECT_ID, run.id(), "test.echo", JsonNodeFactory.instance.objectNode());
        // 工具执行经 principal operator 会清理线程上下文；events 现在校验 AI_CONFIG_READ，需恢复身份
        CurrentUserContext.set(ADMIN);
        List<com.mgdaas.whartonto.ai.harness.model.AgentRunEvent> all = runService.events(PROJECT_ID, run.id(), 0);
        List<com.mgdaas.whartonto.ai.harness.model.AgentRunEvent> tail = runService.events(PROJECT_ID, run.id(), 1);
        assertThat(all.size()).isGreaterThanOrEqualTo(2);
        assertThat(tail).extracting(event -> event.sequenceNumber()).containsExactly(2L);
    }

    @Test
    void autoSkillKeyNormalizesToNullAndRecordsUserInputEvent() {
        CurrentUserContext.set(ADMIN);
        // null 与历史 "auto" 都归一为"未指定":技能由执行期模型自选,创建期不查目录
        AgentRun run = runService.create(PROJECT_ID, "GENERAL", "auto", "CONFIRMATION", null, "帮我分析客户数据");
        assertThat(run.skillKey()).isNull();
        List<com.mgdaas.whartonto.ai.harness.model.AgentRunEvent> events = runService.events(PROJECT_ID, run.id(), 0);
        assertThat(events).extracting(event -> event.eventType())
                .containsExactly("run_started", "user_input");
        assertThat(events.get(1).payloadJson()).contains("帮我分析客户数据");

        AgentRun unspecified = runService.create(PROJECT_ID, "GENERAL", null, "CONFIRMATION", null, null);
        assertThat(unspecified.skillKey()).isNull();
        // 显式指定仍走目录校验
        assertThat(runService.create(PROJECT_ID, "GENERAL", "ontology-modeling", "CONFIRMATION", null).skillKey())
                .isEqualTo("ontology-modeling");
    }

    @Test
    void followUpRunsAggregateIntoOneConversationTimeline() {
        CurrentUserContext.set(ADMIN);
        // 首条消息:无 conversationId → 自动生成,run 记录之
        AgentRun first = runService.create(PROJECT_ID, "GENERAL", null, "CONFIRMATION", null, "第一条消息");
        assertThat(first.conversationId()).isNotNull();
        // 追加消息:携带首 run 的 conversationId → 同会话
        AgentRun second = runService.create(PROJECT_ID, "GENERAL", null, "CONFIRMATION",
                first.conversationId(), "第二条消息");

        // 会话聚合:两轮 user_input 都在,且序号单调递增(跨 run 不重复)
        List<com.mgdaas.whartonto.ai.harness.model.AgentRunEvent> merged =
                runService.conversationEvents(PROJECT_ID, second.id());
        assertThat(merged).extracting(event -> event.eventType())
                .contains("run_started", "user_input", "run_started", "user_input");
        assertThat(merged.stream().filter(event -> "user_input".equals(event.eventType())).toList())
                .extracting(event -> event.payloadJson())
                .containsSequence("{\"content\":\"第一条消息\"}", "{\"content\":\"第二条消息\"}");
        List<Long> sequences = merged.stream()
                .map(com.mgdaas.whartonto.ai.harness.model.AgentRunEvent::sequenceNumber)
                .toList();
        for (int i = 1; i < sequences.size(); i++) {
            assertThat(sequences.get(i)).isGreaterThan(sequences.get(i - 1));
        }
        // 无会话 run(无消息)退化为自身事件
        AgentRun standalone = runService.create(PROJECT_ID, "GENERAL", null, "CONFIRMATION", null, null);
        assertThat(runService.conversationEvents(PROJECT_ID, standalone.id()))
                .extracting(event -> event.eventType()).containsExactly("run_started");
    }

    @Test
    void invokeToolRequiresAiConfigReadBeforeRunLookup() {
        CurrentUserContext.set(ADMIN);
        AgentRun run = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        // 非项目成员（无任何项目权限）调 invokeTool：必须先于 run 存在性校验拒绝，不泄露 run 信息
        CurrentUserContext.set(OUTSIDER);
        assertThat(assertThrows(AppException.class,
                () -> runService.invokeTool(PROJECT_ID, run.id(), "test.echo", JsonNodeFactory.instance.objectNode()))
                .getErrorCode()).isEqualTo("PROJECT_FORBIDDEN");
        // 随机 runId（run 必不存在）：仍须 PROJECT_FORBIDDEN 而非 AI_RUN_NOT_FOUND——
        // 锁死"权限校验先于存在性查找"的顺序，防止重构把权限挪到 lookup 之后泄露可探测性
        assertThat(assertThrows(AppException.class,
                () -> runService.invokeTool(PROJECT_ID, UUID.randomUUID(), "test.echo",
                        JsonNodeFactory.instance.objectNode()))
                .getErrorCode()).isEqualTo("PROJECT_FORBIDDEN");
    }

    @Test
    void autoInScopeRequiresAiConfigManageWhileConfirmationSucceeds() {
        // ANALYST：有 AI_CONFIG_READ 无 AI_CONFIG_MANAGE → AUTO_IN_SCOPE 被拒
        CurrentUserContext.set(ANALYST);
        assertThat(assertThrows(AppException.class,
                () -> runService.create(PROJECT_ID, "modeling", "ontology-modeling", "AUTO_IN_SCOPE", null))
                .getErrorCode()).isEqualTo("AI_RUN_MODE_FORBIDDEN");
        assertThat(assertThrows(AppException.class,
                () -> runService.create(PROJECT_ID, "modeling", null, "AUTO_IN_SCOPE", null))
                .getErrorCode()).isEqualTo("AI_RUN_MODE_FORBIDDEN");
        // 同一用户建 CONFIRMATION run：正常成功，说明 AI_CONFIG_READ 基线不受影响
        AgentRun confirmation = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        assertThat(confirmation.status()).isEqualTo("RUNNING");
        assertThat(confirmation.executionMode()).isEqualTo("CONFIRMATION");

        // PROJECT_ADMIN（AI_CONFIG_MANAGE 全量权限）建 AUTO_IN_SCOPE：成功
        CurrentUserContext.set(ADMIN);
        AgentRun auto = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "AUTO_IN_SCOPE", null);
        assertThat(auto.status()).isEqualTo("RUNNING");
        assertThat(auto.executionMode()).isEqualTo("AUTO_IN_SCOPE");
    }

    @Test
    void createRollsBackRunInsertWhenEventAppendFails() {
        CurrentUserContext.set(ADMIN);
        // 半状态判别：run_started 事件插入失败时，事务必须连带回滚 insertRun+updateRunStatus，
        // 否则库中残留 "RUNNING 无 run_started" 的孤儿 run（M5-A 终审第六项硬前置）
        List<UUID> insertedRunIds = new java.util.ArrayList<>();
        doAnswer(invocation -> {
            AgentRunEvent event = invocation.getArgument(0);
            insertedRunIds.add(event.runId());
            throw new RuntimeException("boom");
        }).when(mapper).insertEvent(any());
        assertThat(assertThrows(RuntimeException.class,
                () -> runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null))
                .getMessage()).isEqualTo("boom");
        reset(mapper);
        // 事件写入确实被触发（判别有效性自证），失败点发生在 run_started
        assertThat(insertedRunIds).hasSize(1);
        assertThat(mapper.findRun(insertedRunIds.get(0), PROJECT_ID)).isNull();
        Integer runsLeft = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_agent_run WHERE id = ?", Integer.class, insertedRunIds.get(0));
        assertThat(runsLeft).isZero();
        Integer eventsLeft = jdbcTemplate.queryForObject(
                "SELECT COUNT(*) FROM ai_agent_event WHERE run_id = ?", Integer.class, insertedRunIds.get(0));
        assertThat(eventsLeft).isZero();
    }

    @Test
    void cancelRollsBackStatusUpdateWhenEventAppendFails() {
        CurrentUserContext.set(ADMIN);
        AgentRun run = runService.create(PROJECT_ID, "modeling", "ontology-modeling", "CONFIRMATION", null);
        // 半状态判别：run_status_changed 事件插入失败时，事务必须连带回滚 CANCELLED 状态更新，
        // 否则库中残留 "CANCELLED 无事件" 的半状态
        doThrow(new RuntimeException("boom")).when(mapper).insertEvent(any());
        assertThat(assertThrows(RuntimeException.class, () -> runService.cancel(PROJECT_ID, run.id()))
                .getMessage()).isEqualTo("boom");
        reset(mapper);
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("RUNNING");
        assertThat(mapper.findEvents(run.id(), PROJECT_ID, 0))
                .extracting(event -> event.eventType())
                .containsExactly("run_started");
    }
}
