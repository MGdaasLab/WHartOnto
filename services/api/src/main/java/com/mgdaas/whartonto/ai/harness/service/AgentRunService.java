package com.mgdaas.whartonto.ai.harness.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentInvocation;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.model.AgentRunStatus;
import com.mgdaas.whartonto.ai.harness.model.ExecutionMode;
import com.mgdaas.whartonto.ai.harness.runtime.ModelingScenarioExecutor;
import com.mgdaas.whartonto.ai.harness.skill.SkillRegistry;
import com.mgdaas.whartonto.ai.harness.tool.ToolGateway;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.service.ProjectService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import java.util.List;
import java.util.Set;
import java.util.UUID;

@Service
public class AgentRunService {
    private static final Set<String> TERMINAL_STATUSES = Set.of("COMPLETED", "FAILED", "CANCELLED", "TIMED_OUT");

    private final AgentRunMapper mapper;
    private final SkillRegistry skillRegistry;
    private final ToolGateway toolGateway;
    private final ProjectService projectService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;
    private final com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus;

    public AgentRunService(AgentRunMapper mapper, SkillRegistry skillRegistry, ToolGateway toolGateway,
                           ProjectService projectService, com.fasterxml.jackson.databind.ObjectMapper objectMapper,
                           com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus) {
        this.mapper = mapper;
        this.skillRegistry = skillRegistry;
        this.toolGateway = toolGateway;
        this.projectService = projectService;
        this.objectMapper = objectMapper;
        this.eventBus = eventBus;
    }

    // 三个 public create 重载都标事务：Spring 代理自调用不走内层事务边界，若只在 7 参重载上标注，
    // 经 4/5 参重载进入的调用会在无事务状态下执行多写（测试类直接调用这些签名）。ToolGateway 不裹事务
    // （工具执行是外部副作用，设计 §6）。原子范围：insertRun+updateRunStatus+事件插入。
    @Transactional
    public AgentRun create(UUID projectId, String scenario, String skillKey, String mode, UUID conversationId) {
        return create(projectId, scenario, skillKey, mode, conversationId, null, null);
    }

    @Transactional
    public AgentRun create(UUID projectId, String scenario, String skillKey, String mode, UUID conversationId,
                           String message) {
        return create(projectId, scenario, skillKey, mode, conversationId, message, null);
    }

    @Transactional
    public AgentRun create(UUID projectId, String scenario, String skillKey, String mode, UUID conversationId,
                           String message, UUID modelId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        // 会话串联:首条消息的 run 没有 conversationId 时自动生成——后续追加消息的 run 携带它,
        // 同一会话的全部 run 由此聚合(工作台跨 run 展示完整历史)
        if (conversationId == null && StringUtils.hasText(message)) {
            conversationId = UUID.randomUUID();
        }
        // scenario 入口校验（Task 5 评审 I-1）：非法值在 create 即拒，不留事后无人执行的 RUNNING 僵尸。
        // 空白归一为 GENERAL；非空只做大小写不敏感的集合校验、原样落库（执行器分发时自会 trim+upper，
        // 保持既有 round-trip 契约不变）；合法集引用 SUPPORTED_SCENARIOS 单一事实源
        if (!StringUtils.hasText(scenario)) {
            scenario = "GENERAL";
        } else if (!ModelingScenarioExecutor.SUPPORTED_SCENARIOS.contains(
                scenario.trim().toUpperCase(java.util.Locale.ROOT))) {
            throw new AppException("AI_SCENARIO_INVALID", "Unsupported scenario: " + scenario);
        }
        // skillKey 可空:未指定=执行期由模型自选(M5-B 落地);历史 "auto" 保留字归一为未指定;显式 key 必须存在于目录
        if (StringUtils.hasText(skillKey) && !"auto".equalsIgnoreCase(skillKey.trim())) {
            skillRegistry.require(skillKey.trim());
        } else {
            skillKey = null;
        }
        ExecutionMode executionMode = parseMode(mode);
        // 自动执行是配置级权限：AUTO_IN_SCOPE 需在 AI_CONFIG_READ 基线之上额外持有 AI_CONFIG_MANAGE，
        // 权限不足以专用错误码拒绝（区别于普通成员的 PROJECT_FORBIDDEN 基线）
        if (executionMode == ExecutionMode.AUTO_IN_SCOPE) {
            try {
                projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_MANAGE);
            } catch (AppException exception) {
                if ("PROJECT_FORBIDDEN".equals(exception.getErrorCode())) {
                    throw new AppException("AI_RUN_MODE_FORBIDDEN", "AUTO_IN_SCOPE requires AI_CONFIG_MANAGE");
                }
                throw exception;
            }
        }
        CurrentUser principal = CurrentUserContext.requireCurrent();
        AgentRun run = new AgentRun(UUID.randomUUID(), projectId, conversationId, scenario, skillKey, "PROJECT",
                executionMode.name(), AgentRunStatus.CREATED.name(), "USER", principal.id(),
                modelId, null, null, 0, null, null, null, null, null);
        mapper.insertRun(run);
        int transitioned = mapper.updateRunStatus(run.id(), projectId, AgentRunStatus.CREATED.name(),
                AgentRunStatus.RUNNING.name(), null, null);
        if (transitioned == 0) {
            throw new AppException("AI_RUN_STATUS_CONFLICT", "Run creation race");
        }
        appendEvent(run.id(), projectId, "run_started",
                "{\"skillKey\":" + (skillKey == null ? "null" : "\"" + skillKey + "\"")
                        + ",\"mode\":\"" + mode + "\"}");
        if (StringUtils.hasText(message)) {
            appendEvent(run.id(), projectId, "user_input",
                    "{\"content\":" + jsonString(message) + "}");
        }
        return mapper.findRun(run.id(), projectId);
    }

    private static String jsonString(String value) {
        return "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n") + "\"";
    }

    public AgentRun get(UUID projectId, UUID runId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        return requireRun(projectId, runId);
    }

    /** 供同域只读端点(如技能目录)复用的项目访问校验。 */
    public void requireProjectAccess(UUID projectId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
    }

    public List<AgentRunEvent> events(UUID projectId, UUID runId, long afterSequence) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        requireRun(projectId, runId);
        return mapper.findEvents(runId, projectId, afterSequence);
    }

    /**
     * 会话事件聚合:同 conversationId 的全部 run(按创建时间升序)的事件按序拼接,
     * 跨 run 序号加 run 顺序偏移,得到单调递增的会话级时间线——工作台追加消息后历史不丢。
     * run 无 conversationId 时退化为单 run 事件。
     */
    public List<AgentRunEvent> conversationEvents(UUID projectId, UUID runId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        AgentRun anchor = requireRun(projectId, runId);
        List<AgentRun> runsInConversation = anchor.conversationId() == null
                ? List.of(anchor)
                : mapper.findRunsByConversation(projectId, anchor.conversationId());
        List<AgentRunEvent> merged = new java.util.ArrayList<>();
        long offset = 0;
        for (AgentRun run : runsInConversation) {
            List<AgentRunEvent> runEvents = mapper.findEvents(run.id(), projectId, 0);
            for (AgentRunEvent event : runEvents) {
                merged.add(new AgentRunEvent(event.id(), event.runId(), event.projectId(),
                        event.sequenceNumber() + offset, event.eventType(), event.payloadJson(), event.createdAt()));
            }
            offset += Math.max(1, runEvents.size() + 1);
        }
        return merged;
    }

    public List<AgentRun> listRuns(UUID projectId, int limit) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        int safeLimit = Math.clamp(limit, 1, 100);
        return mapper.findRunsByProject(projectId, safeLimit);
    }

    /** 列表摘要:会话名取每个 run 首条 user_input 事件内容(截断),供工作台左栏展示。 */
    public List<com.mgdaas.whartonto.ai.harness.api.AgentRunDtos.RunSummaryLite> listRunSummaries(UUID projectId, int limit) {
        List<AgentRun> runs = listRuns(projectId, limit);
        return runs.stream().map(run -> {
            String title = mapper.findEvents(run.id(), projectId, 0).stream()
                    .filter(event -> "user_input".equals(event.eventType()))
                    .findFirst()
                    .map(event -> extractUserInputContent(event.payloadJson()))
                    .filter(StringUtils::hasText)
                    .map(content -> content.length() > 24 ? content.substring(0, 24) + "…" : content)
                    .orElse(null);
            return new com.mgdaas.whartonto.ai.harness.api.AgentRunDtos.RunSummaryLite(
                    run.id().toString(), title, run.status(), run.skillKey(),
                    run.executionMode(), run.scenario(), run.createdAt());
        }).toList();
    }

    private String extractUserInputContent(String payloadJson) {
        if (!StringUtils.hasText(payloadJson)) {
            return null;
        }
        try {
            com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(payloadJson);
            String content = node.path("content").asText(null);
            return content == null ? null : content.trim();
        } catch (Exception exception) {
            return null;
        }
    }

    public List<AgentInvocation> invocations(UUID projectId, UUID runId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        requireRun(projectId, runId);
        return mapper.findInvocationsByRun(runId, projectId);
    }

    public ToolGateway.InvocationOutcome invokeTool(UUID projectId, UUID runId, String toolName, JsonNode args) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        AgentRun run = requireRun(projectId, runId);
        requireStatus(run, "RUNNING", "AI_RUN_NOT_RUNNING");
        return toolGateway.invoke(run, CurrentUserContext.requireCurrent(), toolName, args);
    }

    public ToolGateway.ApprovalOutcome approveTool(UUID projectId, UUID runId, UUID invocationId, boolean approved,
                                                   String expectedArgsHash) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        AgentRun run = requireRun(projectId, runId);
        requireStatus(run, "WAITING_APPROVAL", "AI_RUN_NOT_WAITING_APPROVAL");
        return toolGateway.approve(run, CurrentUserContext.requireCurrent(), invocationId, approved, expectedArgsHash);
    }

    // cancel 同为多写（状态 CAS + run_status_changed 事件），中途失败须整体回滚避免 "CANCELLED 无事件" 半状态
    @Transactional
    public AgentRun cancel(UUID projectId, UUID runId) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        AgentRun run = requireRun(projectId, runId);
        if (TERMINAL_STATUSES.contains(run.status())) {
            throw new AppException("AI_RUN_STATUS_CONFLICT", "Run already finished: " + run.status());
        }
        int updated = mapper.updateRunStatus(runId, projectId, run.status(), "CANCELLED", null, null);
        if (updated == 0) {
            throw new AppException("AI_RUN_STATUS_CONFLICT", "Run state changed concurrently");
        }
        appendEvent(runId, projectId, "run_status_changed", "{\"status\":\"CANCELLED\"}");
        // 终态:终结该 run 的 SSE 流(订阅端连接收尾)
        eventBus.complete(runId);
        return mapper.findRun(runId, projectId);
    }

    private AgentRun requireRun(UUID projectId, UUID runId) {
        AgentRun run = mapper.findRun(runId, projectId);
        if (run == null) {
            throw new AppException("AI_RUN_NOT_FOUND", "Run not found");
        }
        return run;
    }

    private void requireStatus(AgentRun run, String expected, String errorCode) {
        if (!expected.equals(run.status())) {
            throw new AppException(errorCode, "Run status is " + run.status());
        }
    }

    private ExecutionMode parseMode(String mode) {
        try {
            return ExecutionMode.valueOf(mode);
        } catch (IllegalArgumentException exception) {
            throw new AppException("AI_RUN_MODE_INVALID", "Unknown execution mode: " + mode);
        }
    }

    private void appendEvent(UUID runId, UUID projectId, String type, String payloadJson) {
        // 与 ToolGateway#appendEvent 一致：nextEventSequence 为 MAX+1 非原子读，
        // 并发插入命中 uk_ai_agent_event_seq 时重取序号重试一次（Task 3 移交项）
        for (int attempt = 0; attempt < 2; attempt++) {
            long sequence = mapper.nextEventSequence(runId);
            try {
                AgentRunEvent event = new AgentRunEvent(UUID.randomUUID(), runId, projectId, sequence, type,
                        payloadJson, null);
                mapper.insertEvent(event);
                // 落库成功后发布到总线:SSE 订阅者即时收到(无订阅者时静默丢弃)
                eventBus.publish(event);
                return;
            } catch (DuplicateKeyException retry) {
                if (attempt == 1) {
                    throw retry;
                }
            }
        }
    }

    /** SSE 订阅入口:先回放 afterSequence 之后的落库事件,再接续总线实时流。 */
    public reactor.core.publisher.Flux<AgentRunEvent> streamEvents(UUID projectId, UUID runId, long afterSequence) {
        projectService.requirePermission(projectId, ProjectPermission.AI_CONFIG_READ);
        requireRun(projectId, runId);
        java.util.List<AgentRunEvent> replay = mapper.findEvents(runId, projectId, afterSequence);
        return reactor.core.publisher.Flux.fromIterable(replay).concatWith(eventBus.subscribe(runId, afterSequence));
    }
}
