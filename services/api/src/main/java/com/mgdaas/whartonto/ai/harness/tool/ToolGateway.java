package com.mgdaas.whartonto.ai.harness.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.model.AgentRunStatus;
import com.mgdaas.whartonto.ai.harness.model.ExecutionMode;
import com.mgdaas.whartonto.ai.harness.model.PolicyDecision;
import com.mgdaas.whartonto.ai.harness.model.ToolRisk;
import com.mgdaas.whartonto.ai.harness.policy.DefaultToolExecutionPolicy;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.util.DigestUtils;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

// 经 AgentScopeRunPrincipalOperator#toolGateway 以 @Bean 注册（零工具时应用仍可启动），构造签名与设计契约一致
public class ToolGateway {
    public static final Duration APPROVAL_EXPIRY = Duration.ofHours(1);

    private final Map<String, HarnessTool> tools;
    private final AgentRunMapper mapper;
    private final DefaultToolExecutionPolicy policy;
    private final PrincipalOperator principalOperator;
    private final PrincipalResolver principalResolver;
    private final ObjectMapper objectMapper;
    private final com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus;

    public ToolGateway(
            List<HarnessTool> tools,
            AgentRunMapper mapper,
            DefaultToolExecutionPolicy policy,
            PrincipalOperator principalOperator,
            PrincipalResolver principalResolver,
            ObjectMapper objectMapper,
            com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus
    ) {
        this.tools = tools.stream().collect(Collectors.toMap(HarnessTool::name, Function.identity()));
        this.mapper = mapper;
        this.policy = policy;
        this.principalOperator = principalOperator;
        this.principalResolver = principalResolver;
        this.objectMapper = objectMapper;
        this.eventBus = eventBus;
    }

    public record InvocationOutcome(String decision, String status, String resultJson, String errorCode, String message, String argsHash) {
    }

    public record ApprovalOutcome(String status, String resultJson, String errorCode) {
    }

    public InvocationOutcome invoke(AgentRun run, CurrentUser principal, String toolName, JsonNode args) {
        // run 状态守卫（Task 4 评审硬性跟进项②的加强）：invoke 的 run 参数是调用方快照，重新取最新——
        // 只有 RUNNING 才可 invoke：终态（防复活 run 级 ctx）与 WAITING_APPROVAL（防等待期并行批次
        // 再落 PENDING invocation）都拒绝；WAITING_INPUT 同理。M5-C resume 走 execute 重新进入。
        AgentRun latestRun = mapper.findRun(run.id(), run.projectId());
        if (latestRun == null) {
            throw new AppException("AI_RUN_NOT_FOUND", "Run not found");
        }
        if (!"RUNNING".equals(latestRun.status())) {
            throw new AppException("AI_RUN_NOT_RUNNING",
                    "Run cannot accept tool invocations in status " + latestRun.status());
        }
        JsonNode safeArgs = args == null ? objectMapper.valueToTree(Map.of()) : args;
        String argsJson = writeJson(safeArgs);
        String argsHash = DigestUtils.md5DigestAsHex(argsJson.getBytes(StandardCharsets.UTF_8));
        HarnessTool tool = tools.get(toolName);
        if (tool == null) {
            recordInvocation(run, toolName, argsJson, argsHash, "UNKNOWN", run.executionMode(), "DENY", "DENIED",
                    null, "AI_TOOL_NOT_FOUND");
            appendEvent(run, "tool_result", Map.of("toolName", toolName, "errorCode", "AI_TOOL_NOT_FOUND", "status", "DENIED"));
            return new InvocationOutcome("DENY", "DENIED", null, "AI_TOOL_NOT_FOUND",
                    "Tool not found: " + toolName, argsHash);
        }
        AgentInvocation replay = findSucceededSameArgs(run, toolName, argsHash);
        if (replay != null) {
            return new InvocationOutcome("ALLOW", "SUCCEEDED", replay.resultJson(), null,
                    "idempotent replay", argsHash);
        }
        PolicyDecision decision = policy.decide(ExecutionMode.valueOf(run.executionMode()), tool.risk(), false);
        switch (decision.action()) {
            case DENY -> {
                recordInvocation(run, toolName, argsJson, argsHash, tool.risk().name(), run.executionMode(),
                        "DENY", "DENIED", null, "AI_POLICY_DENIED");
                appendEvent(run, "tool_result", Map.of("toolName", toolName, "status", "DENIED", "reason", decision.reason()));
                return new InvocationOutcome("DENY", "DENIED", null, "AI_POLICY_DENIED", decision.reason(), argsHash);
            }
            case REQUIRE_APPROVAL -> {
                UUID invocationId = UUID.randomUUID();
                OffsetDateTime expiresAt = OffsetDateTime.now().plus(APPROVAL_EXPIRY);
                recordInvocationFull(run, invocationId, toolName, argsJson, argsHash, tool.risk().name(),
                        run.executionMode(), "REQUIRE_APPROVAL", "PENDING_APPROVAL", null, null, expiresAt);
                appendEvent(run, "approval_required", Map.of(
                        "invocationId", invocationId.toString(),
                        "toolName", toolName,
                        "args", safeArgs,
                        "risk", tool.risk().name(),
                        "reason", decision.reason(),
                        "argsHash", argsHash,
                        "expiresAt", expiresAt.toString()));
                transitionRun(run, "WAITING_APPROVAL");
                return new InvocationOutcome("REQUIRE_APPROVAL", "PENDING_APPROVAL", null, null,
                        decision.reason(), argsHash);
            }
            default -> {
                return executeAndRecord(run, principal, tool, argsJson, argsHash, null);
            }
        }
    }

    public ApprovalOutcome approve(AgentRun run, CurrentUser approver, UUID invocationId, boolean approved, String expectedArgsHash) {
        AgentInvocation invocation = mapper.findInvocation(invocationId, run.projectId());
        if (invocation == null) {
            throw new AppException("AI_INVOCATION_NOT_FOUND", "Invocation not found");
        }
        // findInvocation 仅按 project 守卫：再校验归属本 run，防止跨 run 误认领（I-1）
        if (!invocation.runId().equals(run.id())) {
            throw new AppException("AI_INVOCATION_NOT_FOUND", "Invocation does not belong to run");
        }
        if (expectedArgsHash != null && !expectedArgsHash.isBlank() && !expectedArgsHash.equals(invocation.argsHash())) {
            throw new AppException("AI_APPROVAL_ARGS_MISMATCH", "Approval args changed");
        }
        int claimed = mapper.claimInvocation(invocationId, "PENDING_APPROVAL", approved ? "APPROVED" : "REJECTED", approver.id());
        if (claimed == 0) {
            throw new AppException("AI_INVOCATION_ALREADY_DECIDED", "Invocation already decided");
        }
        // 竞态复核：claim 成功后重读 run——cancel 抢先迁移为 CANCELLED 后在此拦截，工具不执行（M5-B 安全债①）
        AgentRun latestRun = mapper.findRun(run.id(), run.projectId());
        if (latestRun == null || !"WAITING_APPROVAL".equals(latestRun.status())) {
            throw new AppException("AI_RUN_STATUS_CONFLICT",
                    "Run no longer waiting approval: " + (latestRun == null ? "missing" : latestRun.status()));
        }
        if (invocation.expiresAt() != null && invocation.expiresAt().isBefore(OffsetDateTime.now())) {
            mapper.updateInvocationResult(invocationId, "EXPIRED", null, "AI_APPROVAL_EXPIRED");
            appendEvent(run, "tool_result", Map.of("invocationId", invocationId.toString(), "status", "EXPIRED"));
            // 过期收口：run 回迁 RUNNING，不再永久滞留 WAITING_APPROVAL
            transitionRun(run, "RUNNING");
            throw new AppException("AI_APPROVAL_EXPIRED", "Approval expired");
        }
        HarnessTool tool = tools.get(invocation.toolName());
        if (tool == null) {
            mapper.updateInvocationResult(invocationId, "FAILED", null, "AI_TOOL_NOT_FOUND");
            throw new AppException("AI_TOOL_NOT_FOUND", "Tool no longer registered: " + invocation.toolName());
        }
        if (!approved) {
            mapper.updateInvocationResult(invocationId, "REJECTED", null, "AI_DENIED_BY_USER");
            appendEvent(run, "tool_result", Map.of("invocationId", invocationId.toString(), "status", "REJECTED"));
            transitionRun(run, "RUNNING");
            return new ApprovalOutcome("REJECTED", null, "AI_DENIED_BY_USER");
        }
        // 确认后执行：以发起人身份传播（principalId 重建；查不到退回批准人），工具内资源层鉴权最终裁决
        InvocationOutcome outcome = executeAndRecord(run, principalResolver.resolve(run.principalId(), approver), tool,
                invocation.argsJson(), invocation.argsHash(), invocationId);
        transitionRun(run, "RUNNING");
        return new ApprovalOutcome(outcome.status(), outcome.resultJson(), outcome.errorCode());
    }

    private InvocationOutcome executeAndRecord(AgentRun run, CurrentUser principal, HarnessTool tool,
                                               String argsJson, String argsHash, UUID existingInvocationId) {
        UUID invocationId = existingInvocationId == null ? UUID.randomUUID() : existingInvocationId;
        if (existingInvocationId == null) {
            recordInvocationFull(run, invocationId, tool.name(), argsJson, argsHash, tool.risk().name(),
                    run.executionMode(), "ALLOW", "EXECUTING", null, null, null);
        } else {
            mapper.updateInvocationResult(invocationId, "EXECUTING", null, null);
        }
        // M-4：工具执行与落库/事件分离——执行结果先捕获到局部变量，成功路径的记录与事件移出捕获范围，
        // 避免 appendEvent 失败把已 SUCCEEDED 的 invocation 覆写为 FAILED
        String result = null;
        AppException appException = null;
        Exception otherException = null;
        boolean succeeded = false;
        try {
            JsonNode args = objectMapper.readTree(argsJson);
            result = principalOperator.operate(principal, () -> tool.execute(run, args, principal));
            succeeded = true;
        } catch (AppException exception) {
            appException = exception;
        } catch (Exception exception) {
            otherException = exception;
        }
        if (succeeded) {
            mapper.updateInvocationResult(invocationId, "SUCCEEDED", result, null);
            appendEvent(run, "tool_result", Map.of("toolName", tool.name(), "status", "SUCCEEDED", "result", safeJson(result)));
            return new InvocationOutcome("ALLOW", "SUCCEEDED", result, null, null, argsHash);
        }
        if (appException != null) {
            mapper.updateInvocationResult(invocationId, "FAILED", null, appException.getErrorCode());
            appendEvent(run, "tool_result", Map.of("toolName", tool.name(), "status", "FAILED", "errorCode", appException.getErrorCode()));
            return new InvocationOutcome("ALLOW", "FAILED", null, appException.getErrorCode(), appException.getMessage(), argsHash);
        }
        mapper.updateInvocationResult(invocationId, "FAILED", null, "AI_TOOL_EXECUTION_FAILED");
        appendEvent(run, "tool_result", Map.of("toolName", tool.name(), "status", "FAILED", "errorCode", "AI_TOOL_EXECUTION_FAILED"));
        return new InvocationOutcome("ALLOW", "FAILED", null, "AI_TOOL_EXECUTION_FAILED",
                String.valueOf(otherException.getMessage()), argsHash);
    }

    private AgentInvocation findSucceededSameArgs(AgentRun run, String toolName, String argsHash) {
        return mapper.findInvocationsByRun(run.id(), run.projectId()).stream()
                .filter(invocation -> invocation.toolName().equals(toolName)
                        && invocation.argsHash().equals(argsHash)
                        && "SUCCEEDED".equals(invocation.status()))
                .findFirst()
                .orElse(null);
    }

    private void recordInvocation(AgentRun run, String toolName, String argsJson, String argsHash, String risk,
                                  String mode, String decision, String status, String resultJson, String errorCode) {
        recordInvocationFull(run, UUID.randomUUID(), toolName, argsJson, argsHash, risk, mode, decision, status,
                resultJson, errorCode, null);
    }

    private void recordInvocationFull(AgentRun run, UUID invocationId, String toolName, String argsJson,
                                      String argsHash, String risk, String mode, String decision, String status,
                                      String resultJson, String errorCode, OffsetDateTime expiresAt) {
        mapper.insertInvocation(new AgentInvocation(invocationId, run.id(), run.projectId(), toolName, argsJson,
                argsHash, risk, mode, decision, status, null, resultJson, errorCode, null, null, expiresAt, null, null));
    }

    private void transitionRun(AgentRun run, String targetStatus) {
        AgentRun latest = mapper.findRun(run.id(), run.projectId());
        if (latest == null || latest.status().equals(targetStatus)) {
            return;
        }
        AgentRunStatus current;
        AgentRunStatus target;
        try {
            current = AgentRunStatus.valueOf(latest.status());
            target = AgentRunStatus.valueOf(targetStatus);
        } catch (IllegalArgumentException exception) {
            throw new AppException("AI_RUN_STATUS_CONFLICT", "Unknown run status");
        }
        if (!current.canTransitionTo(target)) {
            throw new AppException("AI_RUN_STATUS_CONFLICT",
                    "Illegal transition " + current + " -> " + target);
        }
        mapper.updateRunStatus(run.id(), run.projectId(), latest.status(), targetStatus, null, null);
    }

    private void appendEvent(AgentRun run, String eventType, Map<String, Object> payload) {
        String payloadJson = writeJson(payload);
        // nextEventSequence 为 MAX+1 非原子读：并发插入命中 uk_ai_agent_event_seq 时重取序号重试一次（Task 3 移交项）
        for (int attempt = 0; attempt < 2; attempt++) {
            long sequence = mapper.nextEventSequence(run.id());
            try {
                com.mgdaas.whartonto.ai.harness.model.AgentRunEvent event =
                        new com.mgdaas.whartonto.ai.harness.model.AgentRunEvent(
                                UUID.randomUUID(), run.id(), run.projectId(), sequence, eventType, payloadJson, null);
                mapper.insertEvent(event);
                eventBus.publish(event);
                return;
            } catch (DuplicateKeyException retry) {
                if (attempt == 1) {
                    throw retry;
                }
            }
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "{}";
        }
    }

    private String safeJson(String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return "{}";
        }
        try {
            objectMapper.readTree(candidate);
            return candidate;
        } catch (Exception exception) {
            return objectMapper.valueToTree(Map.of("text", candidate)).toString();
        }
    }
}
