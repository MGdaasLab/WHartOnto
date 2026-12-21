package com.mgdaas.whartonto.runtime.api;

import java.util.List;
import java.util.UUID;

public record ObjectTraversalRequest(
        UUID objectTypeId,
        String objectKey,
        String direction,
        List<UUID> linkTypeIds,
        Integer maxDepth,
        Integer maxNodes
) {
}
