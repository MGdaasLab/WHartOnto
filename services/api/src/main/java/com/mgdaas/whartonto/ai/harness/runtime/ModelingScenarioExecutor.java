package com.mgdaas.whartonto.ai.harness.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.AgentModelFactory;
import com.mgdaas.whartonto.ai.agent.ModelingPrompts;
import com.mgdaas.whartonto.ai.config.ResolvedModelGatewayConfig;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.skill.SkillRegistry;
import com.mgdaas.whartonto.ai.harness.tool.HarnessTool;
import com.mgdaas.whartonto.ai.harness.tool.ModelingHarnessTools;
import com.mgdaas.whartonto.ai.harness.tool.PrincipalResolver;
import com.mgdaas.whartonto.ai.harness.tool.ToolGateway;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.service.AiProviderConfigService;
import com.mgdaas.whartonto.ai.service.ModelGatewayConfigProvider;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import io.agentscope.core.ReActAgent;
import io.agentscope.core.message.Msg;
import io.agentscope.core.message.MsgRole;
import io.agentscope.core.message.TextBlock;
import io.agentscope.core.model.Model;
import io.agentscope.core.skill.DynamicSkillMiddleware;
import io.agentscope.core.skill.SkillBox;
import io.agentscope.core.skill.repository.AgentSkillRepository;
import io.agentscope.core.skill.repository.ClasspathSkillRepository;
import io.agentscope.core.tool.Toolkit;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/**
 * 统一 run 的建模执行器（M5-B Task 5）。按 scenario 分发：MODELING / GENERAL 走建模执行，
 * 未知 scenario 标 run FAILED（errorCode=AI_SCENARIO_UNKNOWN）——create 已在入口拒绝未知
 * scenario（AI_SCENARIO_INVALID），此处是防御第二层：绕过 create 的触发方也不留 RUNNING 僵尸。
 *
 * <p>流程：读 run（须 RUNNING）→ 首条 user_input 事件取消息 → 解析模型（run.modelId 为空时取
 * 项目默认，缺配置抛 AI_MODEL_NOT_CONFIGURED）→ PrincipalResolver 恢复发起人 → 组装 agent
 * （ModelingPrompts 系统提示前缀 + 官方 ClasspathSkillRepository 动态技能目录，模型自选）→
 * ReAct 循环（工具经 GatewayToolBridge 桥接 ToolGateway，确认流由网关统一裁决）→ 完成后
 * appendEvent assistant_message（全文）→ 终态 COMPLETED / FAILED。
 *
 * <p><b>技能回填</b>：run.skillKey 为 NULL 时，执行后从 DynamicSkillMiddleware 的 SkillBox 反查
 * 模型通过 {@code load_skill_through_path} 实际激活的技能（skillId 形如
 * {@code <frontmatter name>_<source>}，与仓库目录 key 对齐取 frontmatter name）；取不到保持 NULL
 * ——NULL 即"自动选择"语义，不为回填造复杂机制。
 *
 * <p><b>approve-resume 边界（本阶段接受，M5-C 做 resume）</b>：工具触发 REQUIRE_APPROVAL 后
 * 网关把 run 置 WAITING_APPROVAL，桥接工具返回错误文本让模型停轮，执行器检测到 run 已非 RUNNING
 * 即 return（不误标终态）。approve 路径由网关执行工具并把 run 回迁 RUNNING，但模型循环不会
 * 自动续跑——approve 完成后 run 停在 RUNNING 且无新 assistant 输出，直到下一次 execute。
 *
 * <p><b>清理</b>：finally 必调 {@code modelingHarnessTools.cleanup(runId)}（Task 4 评审硬性
 * 跟进项①），防 run 级 workingChanges 草稿跨 run 泄漏。
 */
@Component
public class ModelingScenarioExecutor implements AgentExecutor {
    private static final Logger LOGGER = LoggerFactory.getLogger(ModelingScenarioExecutor.class);
    /** 执行器支持集的单一事实源：create 入口校验（AgentRunService）也引用此常量，避免双源漂移。 */
    public static final Set<String> SUPPORTED_SCENARIOS = Set.of("MODELING", "GENERAL");
    private static final int MAX_ITERS = 30;

    private final AgentRunMapper mapper;
    private final ObjectProvider<HarnessTool> harnessTools;
    private final ToolGateway toolGateway;
    private final ModelingHarnessTools modelingHarnessTools;
    private final PrincipalResolver principalResolver;
    private final ModelGatewayConfigProvider modelGatewayConfigProvider;
    private final AiProviderConfigService aiProviderConfigService;
    private final AgentModelFactory modelFactory;
    private final ModelingPrompts prompts;
    private final SkillRegistry skillRegistry;
    private final ObjectMapper objectMapper;
    private final com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus;

    public ModelingScenarioExecutor(
            AgentRunMapper mapper,
            ObjectProvider<HarnessTool> harnessTools,
            ToolGateway toolGateway,
            ModelingHarnessTools modelingHarnessTools,
            PrincipalResolver principalResolver,
            ModelGatewayConfigProvider modelGatewayConfigProvider,
            AiProviderConfigService aiProviderConfigService,
            AgentModelFactory modelFactory,
            ModelingPrompts prompts,
            SkillRegistry skillRegistry,
            ObjectMapper objectMapper,
            com.mgdaas.whartonto.ai.harness.event.AgentEventBus eventBus
    ) {
        this.mapper = mapper;
        this.harnessTools = harnessTools;
        this.toolGateway = toolGateway;
        this.modelingHarnessTools = modelingHarnessTools;
        this.principalResolver = principalResolver;
        this.modelGatewayConfigProvider = modelGatewayConfigProvider;
        this.aiProviderConfigService = aiProviderConfigService;
        this.modelFactory = modelFactory;
        this.prompts = prompts;
        this.skillRegistry = skillRegistry;
        this.objectMapper = objectMapper;
        this.eventBus = eventBus;
    }

    @Override
    public void execute(UUID projectId, UUID runId) {
        AgentRun run = mapper.findRun(runId, projectId);
        if (run == null) {
            throw new AppException("AI_RUN_NOT_FOUND", "Run not found");
        }
        if (!SUPPORTED_SCENARIOS.contains(scenarioKey(run.scenario()))) {
            // 防御第二层（Task 5 评审 I-1）：create 已拒绝未知 scenario，但任何绕过 create 的触发方
            // 也不能让 run 停成 RUNNING 僵尸——直接收口 FAILED（run_status_changed→FAILED 由
            // transitionTo 产生），异常不外抛
            failRun(projectId, runId, "AI_SCENARIO_UNKNOWN", "Unknown scenario: " + run.scenario());
            return;
        }
        // 前置校验失败（非 RUNNING）对调用方是可重试/可纠正错误：原样抛出，不误标 run FAILED
        AgentRun ready = requireRunning(projectId, runId);
        try {
            doExecute(ready);
        } catch (AppException exception) {
            failRun(projectId, runId, exception.getErrorCode(), exception.getMessage());
        } catch (Exception exception) {
            AppException modeled = modelException(exception);
            failRun(projectId, runId, modeled.getErrorCode(), modeled.getMessage());
        } finally {
            // Task 4 评审硬性跟进项①：终态（含 WAITING_APPROVAL 中断轮）必清 run 级 ctx
            modelingHarnessTools.cleanup(runId);
        }
    }

    private void doExecute(AgentRun run) throws Exception {
        String userMessage = firstUserInput(run);
        if (userMessage == null || userMessage.isBlank()) {
            // 无输入事件无从执行：软跳过（run 保持 RUNNING 等后续输入/M5-C resume），不误标 FAILED
            LOGGER.info("Run {} has no user_input event; leaving it RUNNING without execution", run.id());
            return;
        }
        CurrentUser initiator = principalResolver.resolve(run.principalId(), null);
        if (initiator == null) {
            throw new AppException("AI_RUN_PRINCIPAL_UNRESOLVED", "Run initiator can no longer be resolved");
        }
        // 执行器线程无请求上下文：模型解析（modelOptions/resolve 的 ONTOLOGY_EDIT 校验）依赖
        // CurrentUserContext——以发起人身份临时占据，doExecute 结束后清理
        com.mgdaas.whartonto.identity.security.CurrentUserContext.set(initiator);
        try {
            executeAs(run, userMessage, initiator);
        } finally {
            com.mgdaas.whartonto.identity.security.CurrentUserContext.clear();
        }
    }

    private void executeAs(AgentRun run, String userMessage, CurrentUser initiator) throws Exception {
        ResolvedModelGatewayConfig config = resolveModel(run);
        if (config.enabled() && !config.hasUsableCredentials()) {
            throw new AppException("AI_MODEL_NOT_CONFIGURED", "AI model gateway is not configured");
        }

        try (AgentSkillRepository skillRepository = new ClasspathSkillRepository("skills")) {
            Toolkit toolkit = new Toolkit();
            java.util.concurrent.atomic.AtomicBoolean approvalPending = GatewayToolBridge.registerAll(
                    toolGateway, run, initiator, objectMapper,
                    harnessTools.orderedStream().toList(), toolkit);

            String systemPrompt = prompts.systemPrompt(AiModelingContext.empty(), true);
            Model model = modelFactory.create(config, true);
            ReActAgent agent = ReActAgent.builder()
                    .name("whartonto-harness-" + run.scenario().toLowerCase(Locale.ROOT))
                    .sysPrompt(systemPrompt)
                    .model(model)
                    .toolkit(toolkit)
                    .skillRepository(skillRepository)
                    .maxIters(MAX_ITERS)
                    .build();

            // 流式执行:TextBlockDelta → assistant_delta;ThinkingBlockDelta → thinking_delta(思考过程,
            // 前端折叠行展示)。确认挂起(approvalPending)后本轮循环的模型收尾文本不再进事件流——
            // run 已 WAITING_APPROVAL,用户应在确认后看到的是干净的中断,而非"等待确认"话术混入输出。
            java.util.concurrent.atomic.AtomicReference<Msg> replyRef = new java.util.concurrent.atomic.AtomicReference<>();
            agent.streamEvents(java.util.List.of(userMessage(userMessage)), io.agentscope.core.agent.RuntimeContext.empty())
                    .doOnNext(event -> {
                        if (event instanceof io.agentscope.core.event.TextBlockDeltaEvent deltaEvent) {
                            String delta = deltaEvent.getDelta();
                            if (delta != null && !delta.isEmpty() && !approvalPending.get()) {
                                appendEvent(run.id(), run.projectId(), "assistant_delta",
                                        "{\"delta\":" + jsonString(delta) + "}");
                            }
                        } else if (event instanceof io.agentscope.core.event.ThinkingBlockDeltaEvent thinkingEvent) {
                            // 思考流:确认挂起同样截断
                            String delta = thinkingEvent.getDelta();
                            if (delta != null && !delta.isEmpty() && !approvalPending.get()) {
                                appendEvent(run.id(), run.projectId(), "thinking_delta",
                                        "{\"delta\":" + jsonString(delta) + "}");
                            }
                        } else if (event instanceof io.agentscope.core.event.AgentResultEvent resultEvent) {
                            replyRef.set(resultEvent.getResult());
                        }
                    })
                    .blockLast(blockTimeout(config));
            Msg reply = replyRef.get();

            // 网关可能已把 run 迁出 RUNNING（WAITING_APPROVAL / CANCELLED）：执行器不收口终态，
            // run 留在网关写下的状态等 approve（approve-resume 边界见类注释）
            AgentRun after = mapper.findRun(run.id(), run.projectId());
            if (after == null || !"RUNNING".equals(after.status())) {
                LOGGER.info("Run {} stopped mid-flight with status {} (gateway decision), leaving state as-is",
                        run.id(), after == null ? "missing" : after.status());
                return;
            }

            // 流式已逐段落 delta;若循环未产生任何 delta(纯工具轮/空回复),补一条全文 assistant_message 兜底
            boolean hasDelta = mapper.findEvents(run.id(), run.projectId(), 0).stream()
                    .anyMatch(event -> "assistant_delta".equals(event.eventType()));
            if (!hasDelta) {
                appendAssistantMessage(after, reply);
            }
            backfillSkillKey(after, agent);
            transitionTo(run.projectId(), run.id(), "RUNNING", "COMPLETED", null, null);
        }
    }

    // ---- 组装 ----

    private AgentRun requireRunning(UUID projectId, UUID runId) {
        AgentRun run = mapper.findRun(runId, projectId);
        if (run == null) {
            throw new AppException("AI_RUN_NOT_FOUND", "Run not found");
        }
        if (!"RUNNING".equals(run.status())) {
            throw new AppException("AI_RUN_NOT_RUNNING", "Run status is " + run.status());
        }
        return run;
    }

    private String scenarioKey(String scenario) {
        return scenario == null ? "" : scenario.trim().toUpperCase(Locale.ROOT);
    }

    private String firstUserInput(AgentRun run) {
        return mapper.findEvents(run.id(), run.projectId(), 0).stream()
                .filter(event -> "user_input".equals(event.eventType()))
                .findFirst()
                .map(event -> readContent(event.payloadJson()))
                .orElse(null);
    }

    private String readContent(String payloadJson) {
        if (payloadJson == null || payloadJson.isBlank()) {
            return null;
        }
        try {
            JsonNode node = objectMapper.readTree(payloadJson);
            String content = node.path("content").asText(null);
            return content == null ? null : content.trim();
        } catch (Exception exception) {
            return null;
        }
    }

    private ResolvedModelGatewayConfig resolveModel(AgentRun run) {
        UUID modelId = run.modelId();
        if (modelId == null) {
            // 项目默认模型：modelOptions 权限为 ONTOLOGY_EDIT，执行器线程经发起人身份恢复上下文后调用
            modelId = aiProviderConfigService.modelOptions(run.projectId()).defaultModelId();
            if (modelId == null) {
                throw new AppException("AI_MODEL_NOT_CONFIGURED", "No default model configured for project");
            }
        }
        return modelGatewayConfigProvider.resolve(run.projectId(), modelId);
    }

    private Msg userMessage(String content) {
        return Msg.builder()
                .role(MsgRole.USER)
                .content(TextBlock.builder().text(content).build())
                .build();
    }

    private Duration blockTimeout(ResolvedModelGatewayConfig config) {
        // 单次 block 上限覆盖整个 ReAct 循环（maxIters 次模型往返）：按单次超时的倍数放宽
        return Duration.ofSeconds(Math.max(30, config.timeoutSeconds()) * 4L);
    }

    // ---- 事件与终态 ----

    private void appendAssistantMessage(AgentRun run, Msg reply) {
        String text = reply == null ? "" : reply.getTextContent();
        if (text == null) {
            text = "";
        }
        appendEvent(run.id(), run.projectId(), "assistant_message", "{\"content\":" + jsonString(text) + "}");
    }

    /**
     * 技能回填：run.skillKey 已有显式值不动；NULL 时从 DynamicSkillMiddleware 的 SkillBox
     * 找被激活的技能（isSkillActive）。RC5 的 skillId 形如 {@code <frontmatter name>_<source>}
     * （ClasspathSkillRepository 的 source 为 {@code classpath-skills}），而本仓库 run.skillKey
     * 存目录 key（目录名）——两者在当前技能集下一致（目录 key 与 frontmatter name 同名），
     * 对不齐时按 SkillDescriptor.name 匹配目录条目；都取不到保持 NULL。
     */
    private void backfillSkillKey(AgentRun run, ReActAgent agent) {
        if (run.skillKey() != null && !run.skillKey().isBlank()) {
            return;
        }
        try {
            SkillBox box = agent.getMiddlewares().stream()
                    .filter(DynamicSkillMiddleware.class::isInstance)
                    .map(DynamicSkillMiddleware.class::cast)
                    .map(DynamicSkillMiddleware::getCurrentSkillBox)
                    .filter(java.util.Objects::nonNull)
                    .findFirst()
                    .orElse(null);
            if (box == null) {
                return;
            }
            List<String> activeSkillIds = box.getAllSkillIds().stream()
                    .filter(box::isSkillActive)
                    .toList();
            if (activeSkillIds.isEmpty()) {
                return;
            }
            for (com.mgdaas.whartonto.ai.harness.skill.SkillDescriptor descriptor : skillRegistry.list()) {
                String skillId = descriptor.name() + "_classpath-skills";
                if (activeSkillIds.contains(skillId)) {
                    mapper.updateRunSkillKey(run.id(), run.projectId(), descriptor.key());
                    return;
                }
            }
        } catch (Exception exception) {
            // 回填是尽力而为：失败不影响 run 收口
            LOGGER.debug("Skill backfill failed for run {}: {}", run.id(), String.valueOf(exception.getMessage()));
        }
    }

    private void transitionTo(UUID projectId, UUID runId, String expected, String target,
                              String errorCode, String errorMessage) {
        int updated = mapper.updateRunStatus(runId, projectId, expected, target, errorCode, errorMessage);
        if (updated == 0) {
            throw new AppException("AI_RUN_STATUS_CONFLICT",
                    "Run state changed concurrently while finishing: expected " + expected);
        }
        appendEvent(runId, projectId, "run_status_changed", "{\"status\":\"" + target + "\"}");
        // 终态:终结该 run 的 SSE 流(与 AgentRunService.cancel 同一收尾语义)
        eventBus.complete(runId);
    }

    private void failRun(UUID projectId, UUID runId, String errorCode, String errorMessage) {
        AgentRun latest = mapper.findRun(runId, projectId);
        if (latest == null) {
            LOGGER.warn("Run {} vanished before failure could be recorded", runId);
            return;
        }
        // 只有 RUNNING/WAITING_* 可迁 FAILED；已被 cancel/complete 的 run 不强行覆盖终态
        if ("COMPLETED".equals(latest.status()) || "CANCELLED".equals(latest.status())
                || "TIMED_OUT".equals(latest.status()) || "FAILED".equals(latest.status())) {
            LOGGER.info("Run {} already terminal ({})，skipping FAILED marking", runId, latest.status());
            return;
        }
        try {
            transitionTo(projectId, runId, latest.status(), "FAILED", errorCode, truncate(errorMessage));
        } catch (AppException conflict) {
            LOGGER.warn("Run {} could not be marked FAILED: {}", runId, conflict.getMessage());
        }
    }

    private String truncate(String message) {
        if (message == null) {
            return null;
        }
        return message.length() > 500 ? message.substring(0, 500) : message;
    }

    private void appendEvent(UUID runId, UUID projectId, String type, String payloadJson) {
        // 与 ToolGateway#appendEvent 一致的 MAX+1 重试策略
        for (int attempt = 0; attempt < 2; attempt++) {
            long sequence = mapper.nextEventSequence(runId);
            try {
                AgentRunEvent event = new AgentRunEvent(UUID.randomUUID(), runId, projectId, sequence,
                        type, payloadJson, null);
                mapper.insertEvent(event);
                eventBus.publish(event);
                return;
            } catch (org.springframework.dao.DuplicateKeyException retry) {
                if (attempt == 1) {
                    throw retry;
                }
            }
        }
    }

    private String jsonString(String value) {
        String safe = value == null ? "" : value;
        StringBuilder escaped = new StringBuilder("\"");
        for (char character : safe.toCharArray()) {
            switch (character) {
                case '\\' -> escaped.append("\\\\");
                case '"' -> escaped.append("\\\"");
                case '\n' -> escaped.append("\\n");
                case '\r' -> escaped.append("\\r");
                case '\t' -> escaped.append("\\t");
                default -> {
                    if (character < 0x20) {
                        escaped.append(String.format("\\u%04x", (int) character));
                    } else {
                        escaped.append(character);
                    }
                }
            }
        }
        return escaped.append('"').toString();
    }

    private AppException modelException(Throwable throwable) {
        if (throwable instanceof AppException appException) {
            return appException;
        }
        if (isTimeout(throwable)) {
            return new AppException("AI_MODEL_TIMEOUT", "AI model call timed out");
        }
        String message = throwable.getMessage();
        Throwable root = throwable;
        while (root.getCause() != null) {
            root = root.getCause();
        }
        if (message == null || message.isBlank()) {
            message = root.getMessage();
        }
        return new AppException("AI_MODEL_CALL_FAILED",
                message == null || message.isBlank() ? "AI model call failed" : truncate(message));
    }

    private boolean isTimeout(Throwable throwable) {
        Throwable current = throwable;
        while (current != null) {
            if (current instanceof java.util.concurrent.TimeoutException) {
                return true;
            }
            String message = current.getMessage();
            if (message != null) {
                String normalized = message.toLowerCase(Locale.ROOT);
                if (normalized.contains("timeout") || normalized.contains("timed out")) {
                    return true;
                }
            }
            current = current.getCause();
        }
        return false;
    }
}
