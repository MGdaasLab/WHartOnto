package com.mgdaas.whartonto.ai.harness.tool;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.tool.LayoutTools;
import com.mgdaas.whartonto.ai.agent.tool.LinkTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.PropertyTools;
import com.mgdaas.whartonto.ai.harness.model.AgentRun;
import com.mgdaas.whartonto.ai.harness.model.ToolRisk;
import com.mgdaas.whartonto.ai.model.AiModelingContext;
import com.mgdaas.whartonto.ai.model.AiToolEvent;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import org.springframework.context.annotation.Bean;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;
import java.util.function.BiFunction;

/**
 * 建模 workingChanges 工具的首个生产 HarnessTool 注册（M5-B Task 4）。
 *
 * <p>把既有进程内草稿编辑工具（ObjectTypeTools/PropertyTools/LinkTypeTools/LayoutTools）封装为
 * {@link HarnessTool}：工具操作的是 run 级 {@link ModelingToolContext}（in-memory workingChanges 累积器），
 * 不直接读写库。run 级 ctx 缓存在 {@code ConcurrentHashMap<runId, ctx>}；真实建模上下文（画布 objectTypes 等）
 * 的注入由 Task 5 执行器接入，本阶段未注入时空上下文起步。
 *
 * <p>风险分级：全部 {@link ToolRisk#WRITE}（设计 §4.3 建模属"草稿编辑"级；CONFIRMATION 模式下首次调用
 * 走人工确认卡，批准后执行）。参数校验复用既有工具类内部的 ModelingValues/约束逻辑：底层返回
 * {@code ToolResults.failed} JSON 时转抛 {@link AppException}，网关落 FAILED invocation 并透传既有错误码
 * （如 ONTOLOGY_OBJECT_TYPE_CODE_EXISTS）。
 *
 * <p>成功结果序列化为主 {@link AiToolEvent} JSON（与旧 toolEvents 协议同构，前端 aiToolEvents.ts 白名单
 * 直接消费）；@Bean 方法由 AgentScopeRunPrincipalOperator 的 ObjectProvider 聚合进 ToolGateway。
 */
@org.springframework.stereotype.Component
public class ModelingHarnessTools {

    private final ConcurrentMap<UUID, ModelingToolContext> contexts = new ConcurrentHashMap<>();
    private final ObjectMapper objectMapper;

    public ModelingHarnessTools(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    // ---- run 级上下文管理 ----

    /** 取 run 级 ctx；无则从空建模上下文新建（真实上下文由 Task 5 执行器注入，本阶段空上下文起步）。 */
    public ModelingToolContext contextFor(AgentRun run) {
        return contexts.computeIfAbsent(run.id(), id -> new ModelingToolContext(AiModelingContext.empty()));
    }

    /** run 终态清理：清掉进程内 workingChanges 草稿，防跨 run 泄漏（Task 5 终态时调用）。 */
    public void cleanup(UUID runId) {
        contexts.remove(runId);
    }

    // ---- 工具注册（对齐前端 aiToolEvents.ts 白名单 10 类） ----

    @Bean
    public HarnessTool objectTypeCreateTool() {
        return tool("ontology.objectType.create", (ctx, args) -> new ObjectTypeTools(ctx).createObjectType(
                text(args, "name"), text(args, "code"), text(args, "description")));
    }

    @Bean
    public HarnessTool objectTypeUpdateTool() {
        return tool("ontology.objectType.update", (ctx, args) -> new ObjectTypeTools(ctx).updateObjectType(
                text(args, "object"), text(args, "name"), text(args, "code"), text(args, "description")));
    }

    @Bean
    public HarnessTool objectTypeDeleteTool() {
        return tool("ontology.objectType.delete", (ctx, args) ->
                new ObjectTypeTools(ctx).deleteObjectType(text(args, "object")));
    }

    @Bean
    public HarnessTool propertyCreateTool() {
        return tool("ontology.property.create", (ctx, args) -> new PropertyTools(ctx).addProperty(
                text(args, "object"), text(args, "name"), text(args, "code"), text(args, "dataType"),
                nullableBoolean(args, "required"), text(args, "ruleJson"), text(args, "sourceRef"),
                nullableInteger(args, "sortOrder"), nullableBoolean(args, "primaryKey")));
    }

    @Bean
    public HarnessTool propertyUpdateTool() {
        return tool("ontology.property.update", (ctx, args) -> new PropertyTools(ctx).updateProperty(
                text(args, "object"), text(args, "property"), text(args, "name"), text(args, "code"),
                text(args, "dataType"), nullableBoolean(args, "required"), text(args, "ruleJson"),
                text(args, "sourceRef"), nullableInteger(args, "sortOrder")));
    }

    @Bean
    public HarnessTool propertyDeleteTool() {
        return tool("ontology.property.delete", (ctx, args) ->
                new PropertyTools(ctx).deleteProperty(text(args, "object"), text(args, "property")));
    }

    @Bean
    public HarnessTool linkTypeCreateTool() {
        return tool("ontology.linkType.create", (ctx, args) -> new LinkTypeTools(ctx).createLinkType(
                text(args, "source"), text(args, "target"), text(args, "name"), text(args, "code"),
                text(args, "description"), text(args, "cardinality"), text(args, "ruleJson")));
    }

    @Bean
    public HarnessTool linkTypeUpdateTool() {
        return tool("ontology.linkType.update", (ctx, args) -> new LinkTypeTools(ctx).updateLinkType(
                text(args, "link"), text(args, "source"), text(args, "target"), text(args, "name"),
                text(args, "code"), text(args, "description"), text(args, "cardinality"),
                text(args, "ruleJson")));
    }

    @Bean
    public HarnessTool linkTypeDeleteTool() {
        return tool("ontology.linkType.delete", (ctx, args) ->
                new LinkTypeTools(ctx).deleteLinkType(text(args, "link")));
    }

    @Bean
    public HarnessTool layoutUpdateTool() {
        return tool("ontology.layout.update", (ctx, args) ->
                new LayoutTools(ctx).updateLayout(text(args, "layoutJson")));
    }

    // ---- 执行内核 ----

    private HarnessTool tool(String name, BiFunction<ModelingToolContext, JsonNode, String> action) {
        return new HarnessTool() {
            @Override
            public String name() {
                return name;
            }

            @Override
            public ToolRisk risk() {
                return ToolRisk.WRITE;
            }

            @Override
            public String execute(AgentRun run, JsonNode args, CurrentUser principal) {
                return runTool(run, action, args);
            }
        };
    }

    /**
     * 取 run 级 ctx → 委托既有工具类 → 把本次新记录的主 AiToolEvent 序列化为 JSON 返回；
     * 底层返回 failed 结果时转抛 AppException（既有 errorCode 透传，网关落 FAILED）。
     */
    private String runTool(AgentRun run, BiFunction<ModelingToolContext, JsonNode, String> action, JsonNode args) {
        ModelingToolContext ctx = contextFor(run);
        int eventsBefore = ctx.events().size();
        String rawResult = action.apply(ctx, args);
        List<AiToolEvent> eventsAfter = ctx.events();
        JsonNode parsed = readTree(rawResult);
        if ("failed".equals(parsed.path("status").asText(""))) {
            throw new AppException(
                    parsed.path("errorCode").asText("AI_TOOL_EXECUTION_FAILED"),
                    parsed.path("reason").asText("modeling tool failed"));
        }
        if (eventsAfter.size() <= eventsBefore) {
            // 防御：底层未记录事件（不应发生）时退回原始结果
            return rawResult == null ? "{}" : rawResult;
        }
        return writeJson(eventsAfter.get(eventsBefore));
    }

    // ---- args（JsonNode）→ 既有工具方法参数 ----

    private static String text(JsonNode args, String field) {
        JsonNode node = args == null ? null : args.get(field);
        return node == null || node.isNull() ? null : node.asText();
    }

    private static Boolean nullableBoolean(JsonNode args, String field) {
        JsonNode node = args == null ? null : args.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        return node.isBoolean() ? node.booleanValue() : Boolean.parseBoolean(node.asText());
    }

    private static Integer nullableInteger(JsonNode args, String field) {
        JsonNode node = args == null ? null : args.get(field);
        if (node == null || node.isNull()) {
            return null;
        }
        if (node.isNumber()) {
            return node.intValue();
        }
        try {
            return Integer.valueOf(node.asText().trim());
        } catch (NumberFormatException exception) {
            return null;
        }
    }

    private JsonNode readTree(String raw) {
        try {
            return raw == null ? objectMapper.createObjectNode() : objectMapper.readTree(raw);
        } catch (Exception exception) {
            return objectMapper.createObjectNode();
        }
    }

    private String writeJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception exception) {
            return "{}";
        }
    }
}
