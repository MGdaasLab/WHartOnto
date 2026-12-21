package com.mgdaas.whartonto.integration.api;

import java.util.UUID;

/**
 * WHONTO-94: 重复 discover 后,挂在过期快照上的既有映射报告项。
 * 字段按快照版本化(V27),新快照会重铸全部字段 ID,旧映射引用虽仍指向旧快照
 * 字段行(结构完整),但已与数据集当前快照脱节——激活会被 MAPPING_SCHEMA_OUTDATED
 * 拦截,需要重建 DRAFT 或走 shadow draft 重基。
 */
public record StrandedMappingSummary(
        UUID mappingId,
        String name,
        String status,
        UUID datasetId,
        UUID mappingSchemaSnapshotId,
        UUID datasetSchemaSnapshotId
) {
}
