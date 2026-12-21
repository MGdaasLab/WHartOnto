package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.tool.ModelingHarnessTools;
import com.mgdaas.whartonto.ai.harness.tool.ToolGateway;
import com.mgdaas.whartonto.ai.model.AiToolStatus;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Task 4：建模 workingChanges 工具的生产 HarnessTool 注册。
 * 覆盖：CONFIRMATION 确认流 + workingChanges 生效 + risk=WRITE 落库、
 * READ_ONLY 直接 DENIED、既有错误码透传（FAILED invocation）、run 终态 cleanup。
 */
@SpringBootTest
@ActiveProfiles("test")
class ModelingHarnessToolsTests {
    private static final UUID PROJECT_ID = UUID.fromString("10000000-0000-0000-0000-000000000001");
    private static final CurrentUser PRINCIPAL = new CurrentUser(
            UUID.fromString("00000000-0000-0000-0000-000000000001"), "admin", "Admin", "a@t.cn", 0);
    private static final String OBJECT_TYPE_CREATE = "ontology.objectType.create";

    @Autowired
    private ToolGateway toolGateway;
    @Autowired
    private AgentRunMapper mapper;
    @Autowired
    private ModelingHarnessTools modelingHarnessTools;

    @Test
    void confirmationCreateRequiresApprovalThenAppliesWorkingChange() throws Exception {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");

        ToolGateway.InvocationOutcome pending = toolGateway.invoke(run, PRINCIPAL, OBJECT_TYPE_CREATE,
                objectTypeArgs("客户", "customer"));
        assertThat(pending.decision()).isEqualTo("REQUIRE_APPROVAL");
        assertThat(pending.status()).isEqualTo("PENDING_APPROVAL");

        AgentInvocation invocation = mapper.findInvocationsByRun(run.id(), PROJECT_ID).get(0);
        assertThat(invocation.status()).isEqualTo("PENDING_APPROVAL");
        assertThat(invocation.risk()).isEqualTo("WRITE");
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("WAITING_APPROVAL");
        // 批准前工具未执行：run 级 ctx 无事件、无 workingChanges
        assertThat(modelingHarnessTools.contextFor(run).events()).isEmpty();
        assertThat(modelingHarnessTools.contextFor(run).workingChanges()).isEmpty();

        ToolGateway.ApprovalOutcome approved = toolGateway.approve(run, PRINCIPAL, invocation.id(), true,
                pending.argsHash());
        assertThat(approved.status()).isEqualTo("SUCCEEDED");

        // 工具结果 = 主 AiToolEvent JSON（与旧 toolEvents 协议同构）
        JsonNode result = new ObjectMapper().readTree(approved.resultJson());
        assertThat(result.path("type").asText()).isEqualTo("object.create");
        assertThat(result.path("status").asText()).isEqualTo("APPLIED");
        assertThat(result.path("change").path("after").path("code").asText()).isEqualTo("customer");

        ModelingToolContext ctx = modelingHarnessTools.contextFor(run);
        assertThat(ctx.events()).hasSize(1);
        assertThat(ctx.events().get(0).type()).isEqualTo("object.create");
        assertThat(ctx.events().get(0).status()).isEqualTo(AiToolStatus.APPLIED);
        assertThat(ctx.workingChanges()).hasSize(1);
        assertThat(ctx.workingChanges().get(0).get("type")).isEqualTo("object.create");
        assertThat(ctx.objectTypes()).hasSize(1);
        assertThat(ctx.objectTypes().get(0).get("code")).isEqualTo("customer");

        assertThat(mapper.findInvocation(invocation.id(), PROJECT_ID).status()).isEqualTo("SUCCEEDED");
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("RUNNING");
    }

    @Test
    void readOnlyModeDeniesModelingToolWithoutExecuting() {
        AgentRun run = insertRun("READ_ONLY", "RUNNING");

        ToolGateway.InvocationOutcome outcome = toolGateway.invoke(run, PRINCIPAL, OBJECT_TYPE_CREATE,
                objectTypeArgs("客户", "customer"));
        assertThat(outcome.decision()).isEqualTo("DENY");
        assertThat(outcome.status()).isEqualTo("DENIED");
        assertThat(outcome.errorCode()).isEqualTo("AI_POLICY_DENIED");

        AgentInvocation invocation = mapper.findInvocationsByRun(run.id(), PROJECT_ID).get(0);
        assertThat(invocation.status()).isEqualTo("DENIED");
        assertThat(invocation.risk()).isEqualTo("WRITE");
        assertThat(modelingHarnessTools.contextFor(run).workingChanges()).isEmpty();
    }

    @Test
    void duplicateObjectCodeSurfacesExistingErrorCodeAsFailedInvocation() {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");
        assertThat(approvePending(run, objectTypeArgs("客户", "customer")).status()).isEqualTo("SUCCEEDED");

        // 同编码、不同参数（避开幂等重放）：第二次经确认执行后撞既有校验
        ToolGateway.InvocationOutcome second = toolGateway.invoke(run, PRINCIPAL, OBJECT_TYPE_CREATE,
                objectTypeArgs("客户二", "customer"));
        assertThat(second.decision()).isEqualTo("REQUIRE_APPROVAL");
        UUID secondInvocationId = pendingInvocation(run.id()).id();

        ToolGateway.ApprovalOutcome failed = toolGateway.approve(run, PRINCIPAL, secondInvocationId, true,
                second.argsHash());
        assertThat(failed.status()).isEqualTo("FAILED");
        assertThat(failed.errorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS");

        AgentInvocation failedInvocation = mapper.findInvocation(secondInvocationId, PROJECT_ID);
        assertThat(failedInvocation.status()).isEqualTo("FAILED");
        assertThat(failedInvocation.errorCode()).isEqualTo("ONTOLOGY_OBJECT_TYPE_CODE_EXISTS");
        // 失败不落 workingChanges；run 回 RUNNING
        assertThat(modelingHarnessTools.contextFor(run).workingChanges()).hasSize(1);
        assertThat(mapper.findRun(run.id(), PROJECT_ID).status()).isEqualTo("RUNNING");
    }

    @Test
    void cleanupDropsRunContextSoNextCallStartsFresh() {
        AgentRun run = insertRun("CONFIRMATION", "RUNNING");
        assertThat(approvePending(run, objectTypeArgs("客户", "customer")).status()).isEqualTo("SUCCEEDED");
        assertThat(modelingHarnessTools.contextFor(run).workingChanges()).hasSize(1);

        modelingHarnessTools.cleanup(run.id());

        // 同编码、不同参数（避开幂等重放）：清理后新开空 ctx——编码不再冲突
        ToolGateway.ApprovalOutcome fresh = approvePending(run, objectTypeArgs("客户三", "customer"));
        assertThat(fresh.status()).isEqualTo("SUCCEEDED");
        assertThat(modelingHarnessTools.contextFor(run).events()).hasSize(1);
        assertThat(modelingHarnessTools.contextFor(run).workingChanges()).hasSize(1);
    }

    private ToolGateway.ApprovalOutcome approvePending(AgentRun run, JsonNode args) {
        ToolGateway.InvocationOutcome pending = toolGateway.invoke(run, PRINCIPAL, OBJECT_TYPE_CREATE, args);
        assertThat(pending.decision()).isEqualTo("REQUIRE_APPROVAL");
        AgentInvocation invocation = pendingInvocation(run.id());
        return toolGateway.approve(run, PRINCIPAL, invocation.id(), true, pending.argsHash());
    }

    private AgentInvocation pendingInvocation(UUID runId) {
        return mapper.findInvocationsByRun(runId, PROJECT_ID).stream()
                .filter(invocation -> "PENDING_APPROVAL".equals(invocation.status()))
                .findFirst()
                .orElseThrow(() -> new AssertionError("expected a PENDING_APPROVAL invocation"));
    }

    private JsonNode objectTypeArgs(String name, String code) {
        ObjectNode args = new ObjectMapper().createObjectNode();
        args.put("name", name);
        args.put("code", code);
        return args;
    }

    private AgentRun insertRun(String mode, String status) {
        AgentRun run = new AgentRun(UUID.randomUUID(), PROJECT_ID, null, "modeling", "ontology-modeling",
                "PROJECT", mode, status, "USER", PRINCIPAL.id(), null, null, null, 0, null, null, null, null, null);
        mapper.insertRun(run);
        return run;
    }
}
