package com.mgdaas.whartonto.runtime.api;

import java.util.UUID;

public record ObjectLinkSummary(
        UUID id,
        UUID linkTypeId,
        String direction,
        ObjectRecordSummary neighbor
) {
}
