package com.mgdaas.whartonto.integration.api;

import java.util.List;
import java.util.UUID;

public record MappingDraftPreparationResponse(
        UUID mappingId,
        MappingDraftSummary draft,
        boolean created,
        boolean rebased,
        UUID sourceSchemaSnapshotId,
        UUID targetSchemaSnapshotId,
        int matchedFieldCount,
        int matchedLinkCount,
        List<MappingDraftWarning> warnings
) {
}
