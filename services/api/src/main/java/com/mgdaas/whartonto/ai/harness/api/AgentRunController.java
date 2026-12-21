package com.mgdaas.whartonto.ai.harness.api;

import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.runtime.AgentExecutor;
import com.mgdaas.whartonto.ai.harness.service.AgentRunService;
import com.mgdaas.whartonto.common.api.ApiResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.core.task.TaskExecutor;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/projects/{projectId}/ai/runs")
public class AgentRunController {
    private static final Logger LOGGER = LoggerFactory.getLogger(AgentRunController.class);

    private final AgentRunService runService;
    private final AgentExecutor agentExecutor;
    private final TaskExecutor agentExecutorRunner;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public AgentRunController(
            AgentRunService runService,
            AgentExecutor agentExecutor,
            @Qualifier("agentExecutorRunner") TaskExecutor agentExecutorRunner,
            com.fasterxml.jackson.databind.ObjectMapper objectMapper
    ) {
        this.runService = runService;
        this.agentExecutor = agentExecutor;
        this.agentExecutorRunner = agentExecutorRunner;
        this.objectMapper = objectMapper;
    }

    @PostMapping
    public ApiResponse<AgentRunDtos.CreateRunResponse> create(
            @PathVariable UUID projectId,
            @RequestBody AgentRunDtos.CreateRunRequest request
    ) {
        // skillKey 可空:未指定时技能由执行期模型自选(AgentScope DynamicSkillMiddleware 模式,M5-B 落地);
        // 显式指定才校验。历史 "auto" 保留字按未指定处理。
        String requested = request.skillKey();
        if (requested != null && "auto".equalsIgnoreCase(requested.trim())) {
            requested = null;
        }
        AgentRun run = runService.create(projectId, request.scenario(), requested,
                request.executionMode(), request.conversationId(), request.message(), request.modelId());
        // 仅带 message 的 run 立即触发执行（无输入事件时无从执行，等后续输入/M5-C resume）
        if (request.message() != null && !request.message().isBlank()) {
            triggerExecution(projectId, run.id());
        }
        return ApiResponse.ok(new AgentRunDtos.CreateRunResponse(run.id().toString(), run.status(),
                run.skillKey(), run.executionMode()));
    }

    /**
     * create 的事务提交后异步触发执行器：事务内触发会读到未提交的 run 行；
     * 无事务上下文（测试直调 controller 等）退化为直接提交。执行器自带异常兜底（转 run FAILED）。
     *
     * <p>Runnable 外层再包一层 catch（Task 5 评审 I-1 兜底）：虚线程上无人捕获的 Throwable 只会
     * 静默蒸发——记 log.error（含 runId）保现场；执行器内部已按 failRun 语义收口的路径不会再抛，
     * 这里只兜真正逃逸的异常（如执行器自身 findRun 抛出的基础设施错误）。
     */
    private void triggerExecution(UUID projectId, UUID runId) {
        Runnable task = () -> {
            try {
                agentExecutor.execute(projectId, runId);
            } catch (Throwable throwable) {
                LOGGER.error("Agent executor task for run {} crashed uncaught", runId, throwable);
            }
        };
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    agentExecutorRunner.execute(task);
                }
            });
        } else {
            agentExecutorRunner.execute(task);
        }
    }

    @GetMapping
    public ApiResponse<List<AgentRunDtos.RunSummaryLite>> list(
            @PathVariable UUID projectId,
            @RequestParam(defaultValue = "50") int limit
    ) {
        List<AgentRunDtos.RunSummaryLite> runs = runService.listRunSummaries(projectId, limit);
        return ApiResponse.ok(runs);
    }

    @GetMapping("/{runId}")
    public ApiResponse<RunSummary> get(@PathVariable UUID projectId, @PathVariable UUID runId) {
        AgentRun run = runService.get(projectId, runId);
        List<AgentRunDtos.InvocationDtoLite> invocations = runService.invocations(projectId, runId).stream()
                .map(AgentRunController::toInvocationLite)
                .toList();
        return ApiResponse.ok(new RunSummary(run, invocations));
    }

    @GetMapping("/{runId}/events")
    public ApiResponse<List<AgentRunDtos.EventDto>> events(
            @PathVariable UUID projectId,
            @PathVariable UUID runId,
            @RequestParam(defaultValue = "0") long afterSequence
    ) {
        List<AgentRunDtos.EventDto> events = runService.events(projectId, runId, afterSequence).stream()
                .map(AgentRunController::toEventDto)
                .toList();
        return ApiResponse.ok(events);
    }

    /**
     * 会话事件聚合:同 conversationId 全部 run 的事件按序拼接(跨 run 单调序号)——
     * 工作台追加消息后新 run 面板仍展示完整会话历史。run 无会话时等价单 run events。
     */
    @GetMapping("/{runId}/conversation-events")
    public ApiResponse<List<AgentRunDtos.EventDto>> conversationEvents(
            @PathVariable UUID projectId,
            @PathVariable UUID runId
    ) {
        List<AgentRunDtos.EventDto> events = runService.conversationEvents(projectId, runId).stream()
                .map(AgentRunController::toEventDto)
                .toList();
        return ApiResponse.ok(events);
    }

    /**
     * 真 SSE:先回放 afterSequence 之后的落库事件,再实时推送总线发布——run 终态后流完成、连接收尾。
     * data 为 EventDto JSON(与轮询端点同构),前端按 sequence 去重,断线回退轮询。
     */
    @GetMapping(value = "/{runId}/events/stream", produces = org.springframework.http.MediaType.TEXT_EVENT_STREAM_VALUE)
    public reactor.core.publisher.Flux<org.springframework.http.codec.ServerSentEvent<String>> eventStream(
            @PathVariable UUID projectId,
            @PathVariable UUID runId,
            @RequestParam(defaultValue = "0") long afterSequence
    ) {
        return runService.streamEvents(projectId, runId, afterSequence)
                .map(event -> org.springframework.http.codec.ServerSentEvent.<String>builder()
                        .event(event.eventType())
                        .data(serializeEvent(event))
                        .build());
    }

    private String serializeEvent(com.mgdaas.whartonto.ai.harness.model.AgentRunEvent event) {
        try {
            return objectMapper.writeValueAsString(toEventDto(event));
        } catch (Exception exception) {
            return "{\"type\":\"error\",\"errorCode\":\"AI_EVENT_SERIALIZE_FAILED\"}";
        }
    }

    @PostMapping("/{runId}/approvals/{invocationId}")
    public ApiResponse<AgentRunDtos.ApprovalDto> approve(
            @PathVariable UUID projectId,
            @PathVariable UUID runId,
            @PathVariable UUID invocationId,
            @RequestBody AgentRunDtos.ApprovalRequest request
    ) {
        ToolGatewayApproval outcome = ToolGatewayApproval.from(runService.approveTool(
                projectId, runId, invocationId, request.approved(), request.expectedArgsHash()));
        return ApiResponse.ok(new AgentRunDtos.ApprovalDto(outcome.status(), outcome.resultJson(), outcome.errorCode()));
    }

    @PostMapping("/{runId}/cancel")
    public ApiResponse<RunSummary> cancel(@PathVariable UUID projectId, @PathVariable UUID runId) {
        AgentRun run = runService.cancel(projectId, runId);
        List<AgentRunDtos.InvocationDtoLite> invocations = runService.invocations(projectId, runId).stream()
                .map(AgentRunController::toInvocationLite)
                .toList();
        return ApiResponse.ok(new RunSummary(run, invocations));
    }

    private static AgentRunDtos.EventDto toEventDto(AgentRunEvent event) {
        return new AgentRunDtos.EventDto(event.sequenceNumber(), event.eventType(), event.payloadJson());
    }

    private static AgentRunDtos.InvocationDtoLite toInvocationLite(AgentInvocation invocation) {
        return new AgentRunDtos.InvocationDtoLite(invocation.id().toString(), invocation.toolName(),
                invocation.status(), invocation.risk());
    }

    public record RunSummary(AgentRun run, List<AgentRunDtos.InvocationDtoLite> invocations) {
    }

    // 局部别名避免 controller 依赖 ToolGateway 的完整泛型签名；status/resultJson/errorCode 语义与
    // ToolGateway.ApprovalOutcome 一致
    record ToolGatewayApproval(String status, String resultJson, String errorCode) {
        static ToolGatewayApproval from(com.mgdaas.whartonto.ai.harness.tool.ToolGateway.ApprovalOutcome outcome) {
            return new ToolGatewayApproval(outcome.status(), outcome.resultJson(), outcome.errorCode());
        }
    }
}
