package com.mgdaas.whartonto.ai.agent.tool;

import com.mgdaas.whartonto.ai.model.AiToolEvent;
import io.agentscope.core.tool.Tool;
import io.agentscope.core.tool.ToolParam;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.INVALID_DATA_TYPE;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.INVALID_REQUEST;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.PROPERTY_CODE_EXISTS;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingErrorCodes.TARGET_NOT_FOUND;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.DATA_TYPE_PARAMETER_DESCRIPTION;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.normalizeDataType;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValueConstraints.supportedDataTypes;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.booleanValue;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.defaultText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.intValue;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.nullableText;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.putIfPresent;
import static com.mgdaas.whartonto.ai.agent.tool.ModelingValues.text;

public class PropertyTools {
    private static final String PROPERTY_CREATE = "property.create";
    private static final String PROPERTY_UPDATE = "property.update";
    private static final String PROPERTY_DELETE = "property.delete";
    private static final String OBJECT_UPDATE = "object.update";

    private final ModelingToolContext ctx;

    public PropertyTools(ModelingToolContext ctx) {
        this.ctx = ctx;
    }

    @Tool(name = "add_property", description = "Add a property to an object type.")
    public String addProperty(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object,
            @ToolParam(name = "name", description = "Property display name") String name,
            @ToolParam(name = "code", description = "Unique property code under object") String code,
            @ToolParam(name = "dataType", description = DATA_TYPE_PARAMETER_DESCRIPTION) String dataType,
            @ToolParam(name = "required", description = "Whether this property is required", required = false) Boolean required,
            @ToolParam(name = "ruleJson", description = "Validation rule JSON", required = false) String ruleJson,
            @ToolParam(name = "sourceRef", description = "Optional upstream source reference", required = false) String sourceRef,
            @ToolParam(name = "sortOrder", description = "Sort order", required = false) Integer sortOrder,
            @ToolParam(name = "primaryKey", description = "Whether to select this property as the object's primary key", required = false) Boolean primaryKey
    ) {
        Optional<Map<String, Object>> objectType = ctx.resolveObjectType(object);
        if (objectType.isEmpty()) {
            return fail("add_property", PROPERTY_CREATE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }
        String normalizedName = text(name);
        String normalizedCode = text(code);
        String rawDataType = text(dataType);
        if (normalizedName.isBlank() || normalizedCode.isBlank() || rawDataType.isBlank()) {
            return fail("add_property", PROPERTY_CREATE, "必填字段缺失", object, INVALID_REQUEST);
        }
        Optional<String> dataTypeValue = normalizeDataType(rawDataType);
        if (dataTypeValue.isEmpty()) {
            String propertyRef = "%s.%s".formatted(text(object), normalizedName);
            String reason = "属性类型无效：%s；支持 %s".formatted(rawDataType, supportedDataTypes());
            return fail("add_property", PROPERTY_CREATE, reason, propertyRef, INVALID_DATA_TYPE);
        }
        String normalizedDataType = dataTypeValue.get();
        String objectTypeId = text(objectType.get().get("id"));
        if (ctx.hasPropertyCode(objectTypeId, normalizedCode)) {
            return fail("add_property", PROPERTY_CREATE, "属性编码已存在", object, PROPERTY_CODE_EXISTS);
        }

        Map<String, Object> normalizedArguments = new LinkedHashMap<>();
        normalizedArguments.put("object", object);
        normalizedArguments.put("name", normalizedName);
        normalizedArguments.put("code", normalizedCode);
        normalizedArguments.put("dataType", normalizedDataType);
        normalizedArguments.put("required", booleanValue(required));
        normalizedArguments.put("ruleJson", defaultText(ruleJson, "{}"));
        putIfPresent(normalizedArguments, "sourceRef", nullableText(sourceRef));
        normalizedArguments.put("sortOrder", intValue(sortOrder, 10));
        normalizedArguments.put("primaryKey", booleanValue(primaryKey));

        String entityId = ModelingChanges.deterministicEntityId(
                "add_property",
                PROPERTY_CREATE,
                ctx.nextInvocationIndex(),
                normalizedArguments
        );
        Map<String, Object> after = new LinkedHashMap<>();
        after.put("id", entityId);
        after.put("projectId", defaultText(ctx.projectId(), ""));
        after.put("objectTypeId", objectTypeId);
        after.put("code", normalizedCode);
        after.put("name", normalizedName);
        after.put("dataType", normalizedDataType);
        after.put("required", normalizedArguments.get("required"));
        after.put("ruleJson", normalizedArguments.get("ruleJson"));
        putIfPresent(after, "sourceRef", nullableText(sourceRef));
        after.put("sortOrder", normalizedArguments.get("sortOrder"));

        String summary = "新增属性：" + normalizedName;
        Map<String, Object> change = ModelingChanges.change(PROPERTY_CREATE, entityId, normalizedName, null, after, summary);
        ctx.record(AiToolEvent.applied("add_property", PROPERTY_CREATE,
                "add_property(%s.%s) -> 已写入 diff".formatted(object, normalizedName), change, object));
        if (Boolean.TRUE.equals(primaryKey)) {
            recordPrimaryKeyUpdate("add_property", objectType.get(), normalizedCode, object);
        }
        return ToolResults.applied(entityId, summary);
    }

    @Tool(name = "set_primary_key", description = "Set an object's primary key to one of its existing properties.")
    public String setPrimaryKey(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object,
            @ToolParam(name = "property", description = "Primary property id, name, or code") String property
    ) {
        Optional<Map<String, Object>> objectType = ctx.resolveObjectType(object);
        if (objectType.isEmpty()) {
            return fail("set_primary_key", OBJECT_UPDATE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }
        String objectTypeId = text(objectType.get().get("id"));
        Optional<Map<String, Object>> target = ctx.resolveProperty(objectTypeId, property);
        if (target.isEmpty()) {
            return fail("set_primary_key", OBJECT_UPDATE, "目标属性不存在", property, TARGET_NOT_FOUND);
        }

        String propertyCode = text(target.get().get("code"));
        recordPrimaryKeyUpdate("set_primary_key", objectType.get(), propertyCode, object);
        return ToolResults.applied(objectTypeId, "设置对象主键：" + propertyCode);
    }

    @Tool(name = "clear_primary_key", description = "Clear an object's primary key selection.")
    public String clearPrimaryKey(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object
    ) {
        Optional<Map<String, Object>> objectType = ctx.resolveObjectType(object);
        if (objectType.isEmpty()) {
            return fail("clear_primary_key", OBJECT_UPDATE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }

        String objectTypeId = text(objectType.get().get("id"));
        recordPrimaryKeyUpdate("clear_primary_key", objectType.get(), null, object);
        return ToolResults.applied(objectTypeId, "清除对象主键：" + text(objectType.get().get("name")));
    }

    @Tool(name = "update_property", description = "Update an object type property.")
    public String updateProperty(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object,
            @ToolParam(name = "property", description = "Target property id, name, or code") String property,
            @ToolParam(name = "name", description = "New property display name", required = false) String name,
            @ToolParam(name = "code", description = "New property code", required = false) String code,
            @ToolParam(name = "dataType", description = DATA_TYPE_PARAMETER_DESCRIPTION, required = false) String dataType,
            @ToolParam(name = "required", description = "Whether required", required = false) Boolean required,
            @ToolParam(name = "ruleJson", description = "Validation rule JSON", required = false) String ruleJson,
            @ToolParam(name = "sourceRef", description = "Source reference", required = false) String sourceRef,
            @ToolParam(name = "sortOrder", description = "Sort order", required = false) Integer sortOrder
    ) {
        Optional<Map<String, Object>> objectType = ctx.resolveObjectType(object);
        if (objectType.isEmpty()) {
            return fail("update_property", PROPERTY_UPDATE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }
        String objectTypeId = text(objectType.get().get("id"));
        Optional<Map<String, Object>> target = ctx.resolveProperty(objectTypeId, property);
        if (target.isEmpty()) {
            return fail("update_property", PROPERTY_UPDATE, "目标属性不存在", property, TARGET_NOT_FOUND);
        }

        Map<String, Object> before = new LinkedHashMap<>(target.get());
        String entityId = text(before.get("id"));
        String previousCode = text(before.get("code"));
        boolean updatesPrimaryKey = previousCode.equals(text(objectType.get().get("primaryKeyProperty")));
        String nextCode = defaultText(code, text(before.get("code")));
        if (!nextCode.equals(text(before.get("code"))) && ctx.hasPropertyCode(objectTypeId, nextCode)) {
            return fail("update_property", PROPERTY_UPDATE, "属性编码已存在", property, PROPERTY_CODE_EXISTS);
        }
        String rawDataType = defaultText(dataType, text(before.get("dataType")));
        Optional<String> dataTypeValue = normalizeDataType(rawDataType);
        if (dataTypeValue.isEmpty()) {
            String propertyRef = "%s.%s".formatted(text(object), text(property));
            String reason = "属性类型无效：%s；支持 %s".formatted(rawDataType, supportedDataTypes());
            return fail("update_property", PROPERTY_UPDATE, reason, propertyRef, INVALID_DATA_TYPE);
        }
        String nextDataType = dataTypeValue.get();

        Map<String, Object> after = new LinkedHashMap<>(before);
        putIfPresent(after, "name", nullableText(name));
        after.put("code", nextCode);
        after.put("dataType", nextDataType);
        if (required != null) {
            after.put("required", required);
        }
        putIfPresent(after, "ruleJson", nullableText(ruleJson));
        putIfPresent(after, "sourceRef", nullableText(sourceRef));
        if (sortOrder != null) {
            after.put("sortOrder", sortOrder);
        }

        String entityName = text(after.get("name"));
        String summary = "修改属性：" + entityName;
        Map<String, Object> change = ModelingChanges.change(PROPERTY_UPDATE, entityId, entityName, before, after, summary);
        ctx.record(AiToolEvent.applied("update_property", PROPERTY_UPDATE,
                "update_property(%s.%s) -> 已写入 diff".formatted(object, property), change, object));
        if (updatesPrimaryKey && !previousCode.equals(nextCode)) {
            recordPrimaryKeyUpdate("update_property", objectType.get(), nextCode, object);
        }
        return ToolResults.applied(entityId, summary);
    }

    @Tool(name = "delete_property", description = "Delete an object type property.")
    public String deleteProperty(
            @ToolParam(name = "object", description = "Target object id, name, or code") String object,
            @ToolParam(name = "property", description = "Target property id, name, or code") String property
    ) {
        Optional<Map<String, Object>> objectType = ctx.resolveObjectType(object);
        if (objectType.isEmpty()) {
            return fail("delete_property", PROPERTY_DELETE, "目标对象不存在", object, TARGET_NOT_FOUND);
        }
        Optional<Map<String, Object>> target = ctx.resolveProperty(text(objectType.get().get("id")), property);
        if (target.isEmpty()) {
            return fail("delete_property", PROPERTY_DELETE, "目标属性不存在", property, TARGET_NOT_FOUND);
        }

        Map<String, Object> before = new LinkedHashMap<>(target.get());
        String entityId = text(before.get("id"));
        boolean deletesPrimaryKey = text(before.get("code"))
                .equals(text(objectType.get().get("primaryKeyProperty")));
        String entityName = text(before.get("name"));
        String summary = "删除属性：" + entityName;
        Map<String, Object> change = ModelingChanges.change(PROPERTY_DELETE, entityId, entityName, before, null, summary);
        ctx.record(AiToolEvent.applied("delete_property", PROPERTY_DELETE,
                "delete_property(%s.%s) -> 已写入 diff".formatted(object, property), change, object));
        if (deletesPrimaryKey) {
            recordPrimaryKeyUpdate("delete_property", objectType.get(), null, object);
        }
        return ToolResults.applied(entityId, summary);
    }

    private void recordPrimaryKeyUpdate(
            String toolName,
            Map<String, Object> objectType,
            String primaryKeyProperty,
            String targetRef
    ) {
        Map<String, Object> before = new LinkedHashMap<>(objectType);
        Map<String, Object> after = new LinkedHashMap<>(before);
        after.put("primaryKeyProperty", primaryKeyProperty);
        String entityId = text(before.get("id"));
        String entityName = text(before.get("name"));
        String summary = primaryKeyProperty == null
                ? "清除对象主键：" + entityName
                : "设置对象主键：%s.%s".formatted(entityName, primaryKeyProperty);
        Map<String, Object> change = ModelingChanges.change(
                OBJECT_UPDATE, entityId, entityName, before, after, summary);
        ctx.record(AiToolEvent.applied(toolName, OBJECT_UPDATE,
                "%s(%s) -> 已写入 diff".formatted(toolName, targetRef), change, targetRef));
    }

    private String fail(String toolName, String type, String reason, String targetRef, String errorCode) {
        ctx.record(AiToolEvent.failed(toolName, type, "%s(%s) -> %s".formatted(toolName, targetRef, reason), targetRef, errorCode));
        return ToolResults.failed(errorCode, reason);
    }
}
