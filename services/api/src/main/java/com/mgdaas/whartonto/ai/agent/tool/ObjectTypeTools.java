package com.mgdaas.whartonto.ai.agent.tool;

import com.mgdaas.whartonto.ai.model.AiToolEvent;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.INVALID_REQUEST;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.OBJECT_CODE_EXISTS;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.TARGET_NOT_FOUND;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.defaultText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.nullableText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.putIfPresent;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.text;

public class ObjectTypeTools {
    private static final String OBJECT_CREATE = "object.create";
    private static final String OBJECT_UPDATE = "object.update";
    private static final String OBJECT_DELETE = "object.delete";

    private final ModelingToolContext ctx;

    public ObjectTypeTools(ModelingToolContext ctx) {
        this.ctx = ctx;
    }

    @Tool(name = "create_object_type", description = "Create an ontology object type.")
    public String createObjectType(
            @ToolParam(name = "name", description = "Object type display name") String name,
            @ToolParam(name = "code", description = "Unique object type code") String code,
            @ToolParam(name = "description", description = "Optional object description", required = false) String description
    ) {
        String normalizedName = text(name);
        String normalizedCode = text(code);
        if (normalizedName.isBlank() || normalizedCode.isBlank()) {
            return fail("create_object_type", OBJECT_CREATE, "必填字段缺失", normalizedName, INVALID_REQUEST);
        }
        if (ctx.hasObjectCode(normalizedCode)) {
            return fail("create_object_type", OBJECT_CREATE, "对象编码已存在", normalizedCode, OBJECT_CODE_EXISTS);
        }

        Map<String, Object> normalizedArguments = new LinkedHashMap<>();
        normalizedArguments.put("name", normalizedName);
        normalizedArguments.put("code", normalizedCode);
        putIfPresent(normalizedArguments, "description", nullableText(description));

        String entityId = ModelingChanges.deterministicEntityId(
                "create_object_type",
                OBJECT_CREATE,
                ctx.nextInvocationIndex(),
                normalizedArguments
        );
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", entityId);
        after.put("projectId", defaultText(ctx.projectId(), ""));
        after.put("code", normalizedCode);
        after.put("name", normalizedName);
        putIfPresent(after, "description", nullableText(description));
        after.put("status", "DRAFT");

        String summary = "新增对象：" + normalizedName;
        Map<String, Object> change = ModelingChanges.change(OBJECT_CREATE, entityId, normalizedName, null, after, summary);
        ctx.record(AiToolEvent.applied("create_object_type", OBJECT_CREATE,
                "create_object_type(%s) -> 已写入 diff".formatted(normalizedName), change, normalizedName));
        return ToolResults.applied(entityId, summary);
    }

    @Tool(name = "update_object_type", description = "Update an existing ontology object type.")
    public String updateObjectType(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object,
            @ToolParam(name = "name", description = "New display name", required = false) String name,
            @ToolParam(name = "code", description = "New unique code", required = false) String code,
            @ToolParam(name = "description", description = "New description", required = false) String description
    ) {
        Optional<Map<String, Object>> target = ctx.resolveObjectType(object);
        if (target.isEmpty()) {
            return fail("update_object_type", OBJECT_UPDATE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }

        Map<String, Object> before = new LinkedHashMap<>(target.get());
        String entityId = text(before.get("id"));
        String nextCode = defaultText(code, text(before.get("code")));
        if (!nextCode.equals(text(before.get("code"))) && ctx.hasObjectCode(nextCode)) {
            return fail("update_object_type", OBJECT_UPDATE, "对象编码已存在", nextCode, OBJECT_CODE_EXISTS);
        }

        Map<String, Object> after = new LinkedHashMap<>(before);
        putIfPresent(after, "name", nullableText(name));
        after.put("code", nextCode);
        putIfPresent(after, "description", nullableText(description));

        String entityName = text(after.get("name"));
        String summary = "修改对象：" + entityName;
        Map<String, Object> change = ModelingChanges.change(OBJECT_UPDATE, entityId, entityName, before, after, summary);
        ctx.record(AiToolEvent.applied("update_object_type", OBJECT_UPDATE,
                "update_object_type(%s) -> 已写入 diff".formatted(object), change, object));
        return ToolResults.applied(entityId, summary);
    }

    @Tool(name = "delete_object_type", description = "Delete an existing ontology object type from working changes.")
    public String deleteObjectType(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object
    ) {
        Optional<Map<String, Object>> target = ctx.resolveObjectType(object);
        if (target.isEmpty()) {
            return fail("delete_object_type", OBJECT_DELETE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }

        Map<String, Object> before = new LinkedHashMap<>(target.get());
        String entityId = text(before.get("id"));
        String entityName = text(before.get("name"));
        String summary = "删除对象：" + entityName;
        Map<String, Object> change = ModelingChanges.change(OBJECT_DELETE, entityId, entityName, before, null, summary);
        ctx.record(AiToolEvent.applied("delete_object_type", OBJECT_DELETE,
                "delete_object_type(%s) -> 已写入 diff".formatted(object), change, object));
        return ToolResults.applied(entityId, summary);
    }

    private String fail(String toolName, String type, String reason, String targetRef, String errorCode) {
        ctx.record(AiToolEvent.failed(toolName, type, "%s(%s) -> %s".formatted(toolName, targetRef, reason), targetRef, errorCode));
        return ToolResults.failed(errorCode, reason);
    }
}
