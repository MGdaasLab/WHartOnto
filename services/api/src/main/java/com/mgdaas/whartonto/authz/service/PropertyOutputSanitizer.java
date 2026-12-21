package com.mgdaas.whartonto.authz.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import org.springframework.stereotype.Component;

/**
 * WHONTO-38 Task 4：读路径出口的属性遮蔽器。
 *
 * 语义（binding）：
 * - View-DENY 属性值替换为固定 "***"（TextNode），key 保留；所有读出口统一。
 * - 只收紧不放大：unrestricted / 空 deny 集 / null 输入直通原实例，零开销。
 * - 遮蔽发生在序列化前的出口，绝不就地修改存储/解析出的节点（deepCopy 后替换）。
 * - 遮蔽按 property code（JSON key）匹配；code 冲突（同 code 不同类型）时从严遮蔽。
 * - lineage 值与属性同 View 语义：deny code 对应的贡献值同样遮蔽。
 */
@Component
public class PropertyOutputSanitizer {
    private static final TextNode MASK = TextNode.valueOf("***");

    public JsonNode sanitizeProperties(JsonNode properties, DataAccessProfile profile) {
        if (profile.unrestricted() || profile.propertyViewDenyCodes().isEmpty() || properties == null) {
            return properties;
        }
        // 零交集直通：deny 集非空但 payload 不含任何受限 code 时返回原实例（免深拷贝）
        if (profile.propertyViewDenyCodes().stream().noneMatch(properties::has)) {
            return properties;
        }
        ObjectNode copy = (ObjectNode) properties.deepCopy();
        profile.propertyViewDenyCodes().forEach(code -> {
            if (copy.has(code)) {
                copy.set(code, MASK);
            }
        });
        return copy;
    }

    /**
     * lineage 出口的单值遮蔽：propertyCode 命中 deny code 时整体值替换 "***"。
     * json 类型属性（对象/数组值）同样是整体替换，不做部分遮蔽。
     */
    public JsonNode sanitizeLineageValue(String propertyCode, JsonNode value, DataAccessProfile profile) {
        if (profile.unrestricted() || profile.propertyViewDenyCodes().isEmpty()
                || value == null || !profile.propertyViewDenyCodes().contains(propertyCode)) {
            return value;
        }
        return MASK;
    }
}
