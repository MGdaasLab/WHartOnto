package com.mgdaas.whartonto.ai.harness.runtime;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.tool.HarnessTool;
import com.mgdaas.whartonto.ai.harness.tool.ToolGateway;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import io.agentscope.core.message.ToolResultBlock;
import io.agentscope.core.tool.AgentTool;
import io.agentscope.core.tool.ToolCallParam;
import reactor.core.publisher.Mono;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 把单个 {@link HarnessTool} 桥接为 AgentScope {@link AgentTool}：工具方法体统一调
 * {@code toolGateway.invoke(run, initiator, name, argsJson)}，确认流（REQUIRE_APPROVAL / DENY）由网关统一裁决。
 *
 * <p><b>确认流短路</b>：invoke 返回 REQUIRE_APPROVAL 时返回 {@code [ERROR]} 前缀文本回喂模型
 * （AgentScope 据此把工具结果判为 ERROR 态），并置共享的 {@code approvalPending} 让本轮循环内
 * 任意工具的后续调用直接拒绝——run 已由网关置 WAITING_APPROVAL；执行器在 agent.call 返回后
 * 检测 run 状态非 RUNNING 即不收口终态（approve 后的续跑由 M5-C resume 处理）。
 *
 * <p>参数 schema 用宽松的 {@code object}（additionalProperties=true）：HarnessTool 的真实参数
 * 校验在工具实现内部（ModelingValues 等），不在 schema 层重复声明。
 */
final class GatewayToolBridge implements AgentTool {

    private final ToolGateway toolGateway;
    private final AgentRun run;
    private final CurrentUser initiator;
    private final ObjectMapper objectMapper;
    private final String toolName;
    private final String toolDescription;
    /** 同一 agent 的全部桥接工具共享：任一调用进入等待确认，本轮循环后续调用一并拒绝。 */
    private final AtomicBoolean approvalPending;

    private GatewayToolBridge(ToolGateway toolGateway, AgentRun run, CurrentUser initiator,
                              ObjectMapper objectMapper, HarnessTool tool, AtomicBoolean approvalPending) {
        this.toolGateway = toolGateway;
        this.run = run;
        this.initiator = initiator;
        this.objectMapper = objectMapper;
        this.toolName = tool.name();
        this.toolDescription = "Ontology modeling tool " + tool.name()
                + " (risk=" + tool.risk() + ") routed through the approval gateway.";
        this.approvalPending = approvalPending;
    }

    /** 注册全部桥接工具，返回共享的确认挂起标志（执行器据此停写确认中断轮的 delta）。 */
    static AtomicBoolean registerAll(ToolGateway toolGateway, AgentRun run, CurrentUser initiator,
                                     ObjectMapper objectMapper, Iterable<HarnessTool> tools,
                                     io.agentscope.core.tool.Toolkit toolkit) {
        AtomicBoolean approvalPending = new AtomicBoolean(false);
        for (HarnessTool tool : tools) {
            toolkit.registerAgentTool(
                    new GatewayToolBridge(toolGateway, run, initiator, objectMapper, tool, approvalPending));
        }
        return approvalPending;
    }

    /** 确认挂起后本轮循环的模型收尾文本不应进入事件流（run 已 WAITING_APPROVAL）。 */
    boolean approvalPending() {
        return approvalPending.get();
    }

    @Override
    public String getName() {
        return toolName;
    }

    @Override
    public String getDescription() {
        return toolDescription;
    }

    @Override
    public Map<String, Object> getParameters() {
        Map<String, Object> schema = new LinkedHashMap<>();
        schema.put("type", "object");
        schema.put("properties", new LinkedHashMap<String, Object>());
        schema.put("additionalProperties", true);
        return schema;
    }

    @Override
    public Mono<ToolResultBlock> callAsync(ToolCallParam param) {
        return Mono.fromCallable(() -> ToolResultBlock.text(invokeBridged(param)));
    }

    private String invokeBridged(ToolCallParam param) {
        if (approvalPending.get()) {
            // 等待确认期间模型又发起了调用（含并行批次内的其他工具）：本轮循环已失效，
            // 直接拒绝——网关终态守卫同样会拦，这里避免无效落库并给出明确信号
            return "[ERROR] Tool invocation paused: this run is waiting for human approval of a previous call.";
        }
        JsonNode args = objectMapper.valueToTree(param.getInput() == null ? Map.of() : param.getInput());
        ToolGateway.InvocationOutcome outcome = toolGateway.invoke(run, initiator, toolName, args);
        switch (outcome.decision()) {
            case "REQUIRE_APPROVAL" -> {
                approvalPending.set(true);
                return "[ERROR] Approval required for tool " + toolName
                        + ": waiting for human confirmation. Stop making tool calls and end your reply now.";
            }
            case "DENY" -> {
                return "[ERROR] Tool " + toolName + " denied: " + outcome.message();
            }
            default -> {
                if (!"SUCCEEDED".equals(outcome.status())) {
                    return "[ERROR] Tool " + toolName + " failed ("
                            + outcome.errorCode() + "): " + outcome.message();
                }
                return outcome.resultJson() == null ? "{}" : outcome.resultJson();
            }
        }
    }
}
