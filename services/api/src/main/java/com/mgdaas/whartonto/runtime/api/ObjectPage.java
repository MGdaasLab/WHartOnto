package com.mgdaas.whartonto.runtime.api;

import java.util.List;

public record ObjectPage(
        List<ObjectRecordSummary> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
