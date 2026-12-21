package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.Size;

import java.util.UUID;

/**
 * 分支建模的链接类型部分更新补丁:字段 null = 不改。
 */
public record LinkTypeUpdateRequest(
        @Size(max = 64) String code,
        @Size(max = 128) String name,
        @Size(max = 2000) String description,
        UUID sourceObjectTypeId,
        UUID targetObjectTypeId,
        String cardinality,
        String ruleJson
) {
    public boolean isEmpty() {
        return code == null && name == null && description == null && sourceObjectTypeId == null
                && targetObjectTypeId == null && cardinality == null && ruleJson == null;
    }
}
