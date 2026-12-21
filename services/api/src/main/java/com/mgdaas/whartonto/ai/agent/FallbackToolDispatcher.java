package com.mgdaas.whartonto.ai.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.ai.agent.tool.LayoutTools;
import com.mgdaas.whartonto.ai.agent.tool.LinkTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes;
import com.mgdaas.whartonto.ai.agent.tool.ModelingToolContext;
import com.mgdaas.whartonto.ai.agent.tool.ModelingValues;
import com.mgdaas.whartonto.ai.agent.tool.ObjectTypeTools;
import com.mgdaas.whartonto.ai.agent.tool.PropertyTools;
import com.mgdaas.whartonto.ai.model.AiToolEvent;

import java.util.Map;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.nullableText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.text;

public class FallbackToolDispatcher {
    private static final ObjectMapper MAPPER = new ObjectMapper();

    public void dispatch(FallbackToolPlan plan, ModelingToolContext ctx) {
        if (plan == null || plan.toolCalls().isEmpty()) {
            return;
        }
        ObjectTypeTools objectTools = new ObjectTypeTools(ctx);
        PropertyTools propertyTools = new PropertyTools(ctx);
        LinkTypeTools linkTools = new LinkTypeTools(ctx);
        LayoutTools layoutTools = new LayoutTools(ctx);

        for (FallbackToolCall call : plan.toolCalls()) {
            Map<String, Object> args = call.arguments();
            switch (text(call.name())) {
                case "create_object_type" -> objectTools.createObjectType(
                        text(args.get("name")),
                        text(args.get("code")),
                        nullableText(args.get("description")));
                case "update_object_type" -> objectTools.updateObjectType(
                        text(args.get("object")),
                        nullableText(args.get("name")),
                        nullableText(args.get("code")),
                        nullableText(args.get("description")));
                case "delete_object_type" -> objectTools.deleteObjectType(text(args.get("object")));
                case "add_property" -> propertyTools.addProperty(
                        text(args.get("object")),
                        text(args.get("name")),
                        text(args.get("code")),
                        text(args.get("dataType")),
                        optionalBoolean(args.get("required")),
                        nullableText(args.get("ruleJson")),
                        nullableText(args.get("sourceRef")),
                        optionalInt(args.get("sortOrder")),
                        optionalBoolean(args.get("primaryKey")));
                case "update_property" -> propertyTools.updateProperty(
                        text(args.get("object")),
                        text(args.get("property")),
                        nullableText(args.get("name")),
                        nullableText(args.get("code")),
                        nullableText(args.get("dataType")),
                        optionalBoolean(args.get("required")),
                        nullableText(args.get("ruleJson")),
                        nullableText(args.get("sourceRef")),
                        optionalInt(args.get("sortOrder")));
                case "delete_property" -> propertyTools.deleteProperty(
                        text(args.get("object")),
                        text(args.get("property")));
                case "set_primary_key" -> propertyTools.setPrimaryKey(
                        text(args.get("object")),
                        text(args.get("property")));
                case "clear_primary_key" -> propertyTools.clearPrimaryKey(
                        text(args.get("object")));
                case "create_link_type" -> linkTools.createLinkType(
                        text(args.get("source")),
                        text(args.get("target")),
                        text(args.get("name")),
                        text(args.get("code")),
                        nullableText(args.get("description")),
                        text(args.get("cardinality")),
                        nullableText(args.get("ruleJson")));
                case "update_link_type" -> linkTools.updateLinkType(
                        text(args.get("link")),
                        nullableText(args.get("source")),
                        nullableText(args.get("target")),
                        nullableText(args.get("name")),
                        nullableText(args.get("code")),
                        nullableText(args.get("description")),
                        nullableText(args.get("cardinality")),
                        nullableText(args.get("ruleJson")));
                case "delete_link_type" -> linkTools.deleteLinkType(text(args.get("link")));
                case "update_layout" -> layoutTools.updateLayout(layoutJson(args));
                default -> ctx.record(AiToolEvent.failed(
                        "tool-" + ctx.nextInvocationIndex(),
                        "unknown",
                        "%s -> 未知工具".formatted(text(call.name())),
                        null,
                        ModelingErrorCodes.UNKNOWN_TOOL));
            }
        }
    }

    private Boolean optionalBoolean(Object value) {
        return value == null ? null : ModelingValues.booleanValue(value);
    }

    private Integer optionalInt(Object value) {
        return value == null ? null : ModelingValues.intValue(value, 10);
    }

    private String layoutJson(Map<String, Object> args) {
        Object layoutJson = args.get("layoutJson");
        if (layoutJson != null) {
            return text(layoutJson);
        }
        Object positions = args.get("positions");
        if (positions instanceof String stringValue) {
            return stringValue;
        }
        try {
            return MAPPER.writeValueAsString(positions);
        } catch (Exception exception) {
            return "";
        }
    }
}
