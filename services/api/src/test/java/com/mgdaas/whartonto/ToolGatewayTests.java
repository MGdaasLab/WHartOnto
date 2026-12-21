package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.JsonNodeFactory;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.policy.DefaultToolExecutionPolicy;
import com.mgdaas.whartonto.ai.harness.tool.HarnessTool;
import com.mgdaas.whartonto.ai.harness.tool.PrincipalOperator;
import com.mgdaas.whartonto.ai.harness.tool.PrincipalResolver;
import com.mgdaas.whartonto.ai.harness.tool.ToolGateway;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertThrows;

@SpringBootTest
@ActiveProfiles("test")
@Import(TestHarnessToolsConfig.class)
class ToolGatewayTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final CurrentUser PRINCIPAL = new CurrentUser(
            UUID.fromString("00000000-0000-0000-0000-000000000001"), "admin", "Admin", "a@t.cn", 0);
    // 身份用例捕获：工具执行内记录 CurrentUserContext 与传播的 principal
    private CurrentUser seenPrincipal;

    @Autowired
    private AgentRunMapper mapper;
    @Autowired
    private List<HarnessTool> tools;
    @Autowired
    private DefaultToolExecutionPolicy policy;
    @Autowired
    private PrincipalOperator principalOperator;
    // JdbcPrincipalResolver 真查 user_account（H2 data.sql 种子）
    @Autowired
    private PrincipalResolver principalResolver;
    @Autowired
    private com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus;

    private ToolGateway gateway() {
        return new ToolGateway(tools, mapper, policy, principalOperator, principalResolver, new ObjectMapper(), eventBus);
    }

    private AgentRun insertRun(String mode, String status) {
        AgentRun run = new AgentRun(UUID.randomUUID(), PROJECT_ID, null, "modeling", "ontology-modeling",
                "PROJECT", mode, status, "USER", PRINCIPAL.id(), null, null, null, 0, null, null, null, null, null);
        mapper.insertRun(run);
        return run;
    }

    @Test
    void propagatesPrincipalAndExecutesReadTool() {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");
        ToolGateway.InvocationOutcome outcome = gateway().invoke(run, PRINCIPAL, "test.echo", JsonNodeFactory.instance.objectNode());
        assertThat(outcome.decision()).isEqualTo("ALLOW");
        assertThat(outcome.status()).isEqualTo("SUCCEEDED");
        assertThat(outcome.resultJson()).contains("echo");
        assertThat(mapper.findInvocationsByRun(run.id(), PROJECT_ID)).hasSize(1);
    }

    @Test
    void writeInConfirmationModeRequiresApprovalThenApproveExecutesOnce() {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");
        ToolGateway gateway = gateway();
        ToolGateway.InvocationOutcome pending = gateway.invoke(run, PRINCIPAL, "test.write", JsonNodeFactory.instance.objectNode());
        assertThat(pending.decision()).isEqualTo("REQUIRE_APPROVAL");
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("WAITING_APPROVAL");
        UUID invocationId = mapper.findInvocationsByRun(run.id(), PROJECT_ID).get(0).id();

        ToolGateway.ApprovalOutcome approved = gateway.approve(run, PRINCIPAL, invocationId, true, pending.argsHash());
        assertThat(approved.status()).isEqualTo("SUCCEEDED");
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("RUNNING");

        AppException duplicate = assertThrows(AppException.class,
                () -> gateway.approve(run, PRINCIPAL, invocationId, true, pending.argsHash()));
        assertThat(duplicate.getErrorCode()).isEqualTo("AI_INVOCATION_ALREADY_DECIDED");
    }

    @Test
    void readOnlyModeDeniesWriteToolAndRecordsDenial() {
        AgentRun run = insertRun("READ_ONLY", "RUNNING");
        ToolGateway.InvocationOutcome outcome = gateway().invoke(run, PRINCIPAL, "test.write", JsonNodeFactory.instance.objectNode());
        assertThat(outcome.decision()).isEqualTo("DENY");
        List<AgentInvocation> invocations = mapper.findInvocationsByRun(run.id(), PROJECT_ID);
        assertThat(invocations).hasSize(1);
        assertThat(invocations.get(0).status()).isEqualTo("DENIED");
    }

    @Test
    void unknownToolIsRecordedAsDenied() {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");
        ToolGateway.InvocationOutcome outcome = gateway().invoke(run, PRINCIPAL, "no.such.tool", JsonNodeFactory.instance.objectNode());
        assertThat(outcome.decision()).isEqualTo("DENY");
        assertThat(outcome.errorCode()).isEqualTo("AI_TOOL_NOT_FOUND");
    }

    @Test
    void invokeRejectsRunsOutsideRunningStatus() {
        // 终态与 WAITING_APPROVAL 都拒绝 invoke（Task 4 评审跟进项②：run 参数是快照，网关重查最新态）
        for (String status : List.of("COMPLETED", "FAILED", "CANCELLED", "WAITING_APPROVAL")) {
            AgentRun run = insertRun("CONFIRMATION", status);
            AppException rejected = assertThrows(AppException.class,
                    () -> gateway().invoke(run, PRINCIPAL, "test.echo", JsonNodeFactory.instance.objectNode()));
            assertThat(rejected.getErrorCode()).isEqualTo("AI_RUN_NOT_RUNNING");
            assertThat(mapper.findInvocationsByRun(run.id(), PROJECT_ID)).isEmpty();
        }
    }

    @Test
    void idempotentReplayReturnsRecordedResultWithoutReexecution() {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");
        AtomicInteger executions = new AtomicInteger();
        HarnessTool counting = new HarnessTool() {
            @Override
            public String name() {
                return "test.count";
            }

            @Override
            public com.mgdaas.whartonto.ai.harness.model.ToolRisk risk() {
                return com.mgdaas.whartonto.ai.harness.model.ToolRisk.READ;
            }

            @Override
            public String execute(AgentRun run, com.fasterxml.jackson.databind.JsonNode args, CurrentUser principal) {
                executions.incrementAndGet();
                return "{\"count\":" + executions.get() + "}";
            }
        };
        ToolGateway gateway = new ToolGateway(List.of(counting), mapper, policy, principalOperator,
                (id, fallback) -> fallback, new ObjectMapper(), eventBus);
        com.fasterxml.jackson.databind.JsonNode args = JsonNodeFactory.instance.objectNode();
        ToolGateway.InvocationOutcome first = gateway.invoke(run, PRINCIPAL, "test.count", args);
        ToolGateway.InvocationOutcome replay = gateway.invoke(run, PRINCIPAL, "test.count", args);
        assertThat(executions.get()).isEqualTo(1);
        assertThat(replay.status()).isEqualTo("SUCCEEDED");
        assertThat(replay.resultJson()).isEqualTo(first.resultJson());
    }

    @Test
    void approvingExpiredInvocationMarksExpiredAndReturnsRunToRunning() {
        // 过期用例需直接经 mapper 插入 expires_at 已过的行：网关的 recordInvocationFull 固定 now+1h
        AgentRun run = insertRun("CONFIRMATION", "WAITING_APPROVAL");
        UUID invocationId = UUID.randomUUID();
        mapper.insertInvocation(new AgentInvocation(invocationId, run.id(), PROJECT_ID, "test.write", "{}",
                org.springframework.util.DigestUtils.md5DigestAsHex("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "WRITE", "CONFIRMATION", "REQUIRE_APPROVAL", "PENDING_APPROVAL", null, null, null, null, null,
                java.time.OffsetDateTime.now().minusMinutes(1), null, null));

        AppException expired = assertThrows(AppException.class,
                () -> gateway().approve(run, PRINCIPAL, invocationId, true, null));
        assertThat(expired.getErrorCode()).isEqualTo("AI_APPROVAL_EXPIRED");
        // run 不再滞留 WAITING_APPROVAL：过期收口后回迁 RUNNING，invocation 置 EXPIRED
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("RUNNING");
        assertThat(mapper.findInvocation(invocationId, PROJECT_ID).status()).isEqualTo("EXPIRED");
        assertThat(mapper.findInvocation(invocationId, PROJECT_ID).errorCode()).isEqualTo("AI_APPROVAL_EXPIRED");
    }

    @Test
    void approveAfterRunCancelledThrowsConflictWithoutExecutingTool() {
        // cancel↔approve 竞态：service 层 requireStatus(WAITING_APPROVAL) 已过、网关 claim 成功后，
        // cancel 抢先把 run 迁移为 CANCELLED——approve 执行前重读 run 必须发现并拒绝执行
        AgentRun run = insertRun("CONFIRMATION", "WAITING_APPROVAL");
        AtomicInteger executions = new AtomicInteger();
        HarnessTool countingWrite = new HarnessTool() {
            @Override
            public String name() {
                return "test.race-write";
            }

            @Override
            public com.mgdaas.whartonto.ai.harness.model.ToolRisk risk() {
                return com.mgdaas.whartonto.ai.harness.model.ToolRisk.WRITE;
            }

            @Override
            public String execute(AgentRun run, com.fasterxml.jackson.databind.JsonNode args, CurrentUser principal) {
                executions.incrementAndGet();
                return "{\"executed\":true}";
            }
        };
        ToolGateway gateway = new ToolGateway(List.of(countingWrite), mapper, policy, principalOperator,
                (id, fallback) -> fallback, new ObjectMapper(), eventBus);
        UUID invocationId = UUID.randomUUID();
        mapper.insertInvocation(new AgentInvocation(invocationId, run.id(), PROJECT_ID, "test.race-write", "{}",
                org.springframework.util.DigestUtils.md5DigestAsHex("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "WRITE", "CONFIRMATION", "REQUIRE_APPROVAL", "PENDING_APPROVAL", null, null, null, null, null, null,
                null, null));

        // 模拟 cancel 抢先：claim 语义上 approve 已成功认领（此处直接造 PENDING_APPROVAL 行后置为 CANCELLED run）
        int cancelled = mapper.updateRunStatus(run.id(), PROJECT_ID, "WAITING_APPROVAL", "CANCELLED", null, null);
        assertThat(cancelled).isEqualTo(1);

        AppException conflict = assertThrows(AppException.class,
                () -> gateway.approve(run, PRINCIPAL, invocationId, true, null));
        assertThat(conflict.getErrorCode()).isEqualTo("AI_RUN_STATUS_CONFLICT");
        assertThat(executions.get()).isEqualTo(0);
    }

    @Test
    void approveExecutesToolAsRunInitiatorRatherThanApprover() {
        // 跨用户批准：run 发起人是 analyst（...0002），批准人是 admin（...0001）
        // JdbcPrincipalResolver 真查 user_account 重建发起人——工具内 requireUserId 必须是发起人 id
        UUID initiatorId = UUID.fromString("00000000-0000-0000-0000-000000000002");
        AgentRun run = new AgentRun(UUID.randomUUID(), PROJECT_ID, null, "modeling", "ontology-modeling",
                "PROJECT", "CONFIRMATION", "WAITING_APPROVAL", "USER", initiatorId, null, null, null, 0,
                null, null, null, null, null);
        mapper.insertRun(run);
        UUID invocationId = UUID.randomUUID();
        mapper.insertInvocation(new AgentInvocation(invocationId, run.id(), PROJECT_ID, "test.identity", "{}",
                org.springframework.util.DigestUtils.md5DigestAsHex("{}".getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                "WRITE", "CONFIRMATION", "REQUIRE_APPROVAL", "PENDING_APPROVAL", null, null, null, null, null,
                null, null, null));

        seenPrincipal = null;
        HarnessTool identityCapture = new HarnessTool() {
            @Override
            public String name() {
                return "test.identity";
            }

            @Override
            public com.mgdaas.whartonto.ai.harness.model.ToolRisk risk() {
                return com.mgdaas.whartonto.ai.harness.model.ToolRisk.WRITE;
            }

            @Override
            public String execute(AgentRun run, com.fasterxml.jackson.databind.JsonNode args, CurrentUser principal) {
                // 记录线程上下文身份与传播的 principal：两者必须都是发起人
                assertThat(CurrentUserContext.requireUserId()).isEqualTo(initiatorId);
                seenPrincipal = principal;
                return "{\"identity\":\"" + principal.username() + "\"}";
            }
        };
        ToolGateway gateway = new ToolGateway(List.of(identityCapture), mapper, policy, principalOperator,
                principalResolver, new ObjectMapper(), eventBus);

        ToolGateway.ApprovalOutcome outcome = gateway.approve(run, PRINCIPAL, invocationId, true, null);

        assertThat(outcome.status()).isEqualTo("SUCCEEDED");
        // 传播断言：resolved 身份必须携带发起人的标识字段（数据库重建，而非批准人回退）
        assertThat(seenPrincipal).isNotNull();
        assertThat(seenPrincipal.id()).isEqualTo(initiatorId);
        assertThat(seenPrincipal.username()).isEqualTo("analyst");
        assertThat(seenPrincipal.email()).isEqualTo("analyst@whartonto.local");
        assertThat(seenPrincipal.id()).isNotEqualTo(PRINCIPAL.id());
        // ThreadLocal 由 principalOperator 在执行后清理
        assertThat(CurrentUserContext.current()).isEmpty();
    }
}
