package com.mgdaas.whartonto.runtime.api;

import java.util.List;
import java.util.UUID;

public record ObjectTraversalResult(
        List<TraversalNode> nodes,
        List<TraversalEdge> edges,
        int reachedDepth,
        boolean truncated,
        List<TraversalGroup> groups
) {
    public record TraversalNode(int depth, ObjectRecordSummary object) {
    }

    public record TraversalEdge(UUID linkId, UUID linkTypeId, UUID sourceObjectId, UUID targetObjectId) {
    }

    public record TraversalGroup(UUID linkTypeId, UUID neighborObjectTypeId, String direction, int count) {
    }
}
