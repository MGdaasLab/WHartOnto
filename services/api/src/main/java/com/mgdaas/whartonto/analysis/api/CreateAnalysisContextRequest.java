package com.mgdaas.whartonto.analysis.api;

import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;

import java.util.UUID;

public record CreateAnalysisContextRequest(
        String sourceType,
        UUID objectSetId,
        ObjectQueryRequest query
) {
}
