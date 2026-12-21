package com.mgdaas.whartonto.runtime.api;

import java.util.List;

public record ObjectLinkPage(
        List<ObjectLinkSummary> items,
        int page,
        int size,
        long totalElements,
        int totalPages
) {
}
