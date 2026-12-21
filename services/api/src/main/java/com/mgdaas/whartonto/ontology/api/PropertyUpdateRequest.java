package com.mgdaas.whartonto.ontology.api;

import jakarta.validation.constraints.Size;

/**
 * 分支建模的部分更新补丁:字段 null = 不改,after 只携带请求字段,
 * 发布时 DiffApplier 对缺省字段保留原值。
 */
public record PropertyUpdateRequest(
        @Size(max = 64) String code,
        @Size(max = 128) String name,
        @Size(max = 64) String dataType,
        Boolean required,
        String ruleJson,
        @Size(max = 255) String sourceRef,
        Integer sortOrder
) {
    public boolean isEmpty() {
        return code == null && name == null && dataType == null && required == null
                && ruleJson == null && sourceRef == null && sortOrder == null;
    }
}
