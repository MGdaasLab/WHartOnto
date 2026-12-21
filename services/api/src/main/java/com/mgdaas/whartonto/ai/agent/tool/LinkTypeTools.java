package com.mgdaas.whartonto.ai.agent.tool;

import com.mgdaas.whartonto.ai.model.AiToolEvent;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.INVALID_CARDINALITY;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.INVALID_REQUEST;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.LINK_CODE_EXISTS;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.TARGET_NOT_FOUND;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.CARDINALITY_PARAMETER_DESCRIPTION;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.normalizeCardinality;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.supportedCardinalities;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.defaultText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.nullableText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.putIfPresent;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.text;

public class LinkTypeTools {
    private static final String LINK_CREATE = "link.create";
    private static final String LINK_UPDATE = "link.update";
    private static final String LINK_DELETE = "link.delete";

    private final ModelingToolContext ctx;

    public LinkTypeTools(ModelingToolContext ctx) {
        this.ctx = ctx;
    }

    @Tool(name = "create_link_type", description = "Create a relationship between two object types.")
    public String createLinkType(
            @ToolParam(name = "source", description = "Source object id, name, or code") String source,
            @ToolParam(name = "target", description = "Target object id, name, or code") String target,
            @ToolParam(name = "name", description = "Link display name") String name,
            @ToolParam(name = "code", description = "Unique link code") String code,
            @ToolParam(name = "description", description = "Optional description", required = false) String description,
            @ToolParam(name = "cardinality", description = CARDINALITY_PARAMETER_DESCRIPTION) String cardinality,
            @ToolParam(name = "ruleJson", description = "Rule JSON", required = false) String ruleJson
    ) {
        Optional<Map<String, Object>> sourceObject = ctx.resolveObjectType(source);
        Optional<Map<String, Object>> targetObject = ctx.resolveObjectType(target);
        String targetRef = text(source) + "->" + text(target);
        if (sourceObject.isEmpty() || targetObject.isEmpty()) {
            return fail("create_link_type", LINK_CREATE, "目标对象不存在", targetRef, TARGET_NOT_FOUND);
        }

        String normalizedName = text(name);
        String normalizedCode = text(code);
        String rawCardinality = text(cardinality);
        if (normalizedName.isBlank() || normalizedCode.isBlank() || rawCardinality.isBlank()) {
            return fail("create_link_type", LINK_CREATE, "必填字段缺失", targetRef, INVALID_REQUEST);
        }
        Optional<String> cardinalityValue = normalizeCardinality(rawCardinality);
        if (cardinalityValue.isEmpty()) {
            String reason = "关系基数无效：%s；支持 %s".formatted(rawCardinality, supportedCardinalities());
            return fail("create_link_type", LINK_CREATE, reason, targetRef, INVALID_CARDINALITY);
        }
        String normalizedCardinality = cardinalityValue.get();
        if (ctx.hasLinkCode(normalizedCode)) {
            return fail("create_link_type", LINK_CREATE, "链接编码已存在", normalizedCode, LINK_CODE_EXISTS);
        }

        Map<String, Object> normalizedArguments = new LinkedHashMap<>();
        normalizedArguments.put("source", source);
        normalizedArguments.put("target", target);
        normalizedArguments.put("name", normalizedName);
        normalizedArguments.put("code", normalizedCode);
        putIfPresent(normalizedArguments, "description", nullableText(description));
        normalizedArguments.put("cardinality", normalizedCardinality);
        normalizedArguments.put("ruleJson", defaultText(ruleJson, "{}"));
        String entityId = ModelingChanges.deterministicEntityId(
                "create_link_type",
                LINK_CREATE,
                ctx.nextInvocationIndex(),
                normalizedArguments
        );

        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", entityId);
        after.put("projectId", defaultText(ctx.projectId(), ""));
        after.put("code", normalizedCode);
        after.put("name", normalizedName);
        putIfPresent(after, "description", nullableText(description));
        after.put("sourceObjectTypeId", text(sourceObject.get().get("id")));
        after.put("targetObjectTypeId", text(targetObject.get().get("id")));
        after.put("cardinality", normalizedCardinality);
        after.put("ruleJson", normalizedArguments.get("ruleJson"));

        String summary = "新增链接：" + normalizedName;
        Map<String, Object> change = ModelingChanges.change(LINK_CREATE, entityId, normalizedName, null, after, summary);
        ctx.record(AiToolEvent.applied("create_link_type", LINK_CREATE,
                "create_link_type(%s) -> 已写入 diff".formatted(normalizedName), change, targetRef));
        return ToolResults.applied(entityId, summary);
    }

    @Tool(name = "update_link_type", description = "Update an ontology link type.")
    public String updateLinkType(
            @ToolParam(name = "link", description = "Target link id, name, or code") String link,
            @ToolParam(name = "source", description = "New source object id, name, or code", required = false) String source,
            @ToolParam(name = "target", description = "New target object id, name, or code", required = false) String target,
            @ToolParam(name = "name", description = "New display name", required = false) String name,
            @ToolParam(name = "code", description = "New unique code", required = false) String code,
            @ToolParam(name = "description", description = "New description", required = false) String description,
            @ToolParam(name = "cardinality", description = CARDINALITY_PARAMETER_DESCRIPTION, required = false) String cardinality,
            @ToolParam(name = "ruleJson", description = "Rule JSON", required = false) String ruleJson
    ) {
        Optional<Map<String, Object>> targetLink = ctx.resolveLinkType(link);
        if (targetLink.isEmpty()) {
            return fail("update_link_type", LINK_UPDATE, "目标链接不存在", link, TARGET_NOT_FOUND);
        }
        Map<String, Object> before = new LinkedHashMap<>(targetLink.get());
        String entityId = text(before.get("id"));
        String nextCode = defaultText(code, text(before.get("code")));
        if (!nextCode.equals(text(before.get("code"))) && ctx.hasLinkCode(nextCode)) {
            return fail("update_link_type", LINK_UPDATE, "链接编码已存在", nextCode, LINK_CODE_EXISTS);
        }
        String rawCardinality = defaultText(cardinality, text(before.get("cardinality")));
        Optional<String> cardinalityValue = normalizeCardinality(rawCardinality);
        if (cardinalityValue.isEmpty()) {
            String reason = "关系基数无效：%s；支持 %s".formatted(rawCardinality, supportedCardinalities());
            return fail("update_link_type", LINK_UPDATE, reason, link, INVALID_CARDINALITY);
        }
        String nextCardinality = cardinalityValue.get();

        Map<String, Object> after = new LinkedHashMap<>(before);
        putIfPresent(after, "name", nullableText(name));
        after.put("code", nextCode);
        putIfPresent(after, "description", nullableText(description));
        after.put("cardinality", nextCardinality);
        putIfPresent(after, "ruleJson", nullableText(ruleJson));
        if (nullableText(source) != null) {
            Optional<Map<String, Object>> sourceObject = ctx.resolveObjectType(source);
            if (sourceObject.isEmpty()) {
                return fail("update_link_type", LINK_UPDATE, "源对象不存在", source, TARGET_NOT_FOUND);
            }
            after.put("sourceObjectTypeId", text(sourceObject.get().get("id")));
        }
        if (nullableText(target) != null) {
            Optional<Map<String, Object>> targetObject = ctx.resolveObjectType(target);
            if (targetObject.isEmpty()) {
                return fail("update_link_type", LINK_UPDATE, "目标对象不存在", target, TARGET_NOT_FOUND);
            }
            after.put("targetObjectTypeId", text(targetObject.get().get("id")));
        }

        String entityName = text(after.get("name"));
        String summary = "修改链接：" + entityName;
        Map<String, Object> change = ModelingChanges.change(LINK_UPDATE, entityId, entityName, before, after, summary);
        ctx.record(AiToolEvent.applied("update_link_type", LINK_UPDATE,
                "update_link_type(%s) -> 已写入 diff".formatted(link), change, link));
        return ToolResults.applied(entityId, summary);
    }

    @Tool(name = "delete_link_type", description = "Delete an ontology link type.")
    public String deleteLinkType(
            @ToolParam(name = "link", description = "Target link id, name, or code") String link
    ) {
        Optional<Map<String, Object>> targetLink = ctx.resolveLinkType(link);
        if (targetLink.isEmpty()) {
            return fail("delete_link_type", LINK_DELETE, "目标链接不存在", link, TARGET_NOT_FOUND);
        }
        Map<String, Object> before = new LinkedHashMap<>(targetLink.get());
        String entityId = text(before.get("id"));
        String entityName = text(before.get("name"));
        String summary = "删除链接：" + entityName;
        Map<String, Object> change = ModelingChanges.change(LINK_DELETE, entityId, entityName, before, null, summary);
        ctx.record(AiToolEvent.applied("delete_link_type", LINK_DELETE,
                "delete_link_type(%s) -> 已写入 diff".formatted(link), change, link));
        return ToolResults.applied(entityId, summary);
    }

    private String fail(String toolName, String type, String reason, String targetRef, String errorCode) {
        ctx.record(AiToolEvent.failed(toolName, type, "%s(%s) -> %s".formatted(toolName, targetRef, reason), targetRef, errorCode));
        return ToolResults.failed(errorCode, reason);
    }
}
