package com.mgdaas.whartonto.ontology.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * enum 属性 ruleJson 键名规范化(工单 Jy51zUqEYvJIJfCk)。
 *
 * 历史上两套键名并存:早期 skill 文档写 {"values":[...]}(d6970e10),
 * 后续 REST-API.md 与 MCP enumValues 捷径统一为 {"enumValues":[...]}。
 * 服务端此前不做规范化,传什么存什么,导致同一环境两套键名并存。
 *
 * 规范:写入 enum 属性时,顶层 "values" 数组改名为 "enumValues";
 * 已是 enumValues(或两者同传,enumValues 优先)保持不变;其余内容原样保留。
 * 非 enum 属性不动。解析失败不阻断写入(保持旧行为,ruleJson 是自由 JSON)。
 */
final class EnumRuleJson {
    private static final String ENUM_DATA_TYPE = "enum";
    private static final String LEGACY_KEY = "values";
    private static final String CANONICAL_KEY = "enumValues";

    private EnumRuleJson() {
    }

    /**
     * 对 enum 属性的 ruleJson 做键名规范化;其余 dataType 原样返回。
     *
     * @param dataType 属性数据类型(大小写不敏感)
     * @param ruleJson 原始 ruleJson(可为 null/空,此时返回 null 由调用方兜底 "{}")
     * @param objectMapper Jackson 实例
     */
    static String normalize(String dataType, String ruleJson, ObjectMapper objectMapper) {
        if (ruleJson == null || ruleJson.isBlank() || dataType == null
                || !ENUM_DATA_TYPE.equalsIgnoreCase(dataType.trim())) {
            return ruleJson;
        }
        try {
            JsonNode root = objectMapper.readTree(ruleJson);
            if (!root.isObject() || !root.has(LEGACY_KEY) || !root.get(LEGACY_KEY).isArray()) {
                return ruleJson;
            }
            if (root.has(CANONICAL_KEY)) {
                // 两键同传:enumValues 为准,丢弃 legacy values,避免双键歧义
                ((ObjectNode) root).remove(LEGACY_KEY);
                return objectMapper.writeValueAsString(root);
            }
            ((ObjectNode) root).set(CANONICAL_KEY, root.get(LEGACY_KEY));
            ((ObjectNode) root).remove(LEGACY_KEY);
            return objectMapper.writeValueAsString(root);
        } catch (Exception exception) {
            return ruleJson;
        }
    }
}
