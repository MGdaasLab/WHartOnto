package com.mgdaas.whartonto.runtime.api;

import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;

public record CreateObjectSetRequest(
        String name,
        String description,
        String mode,
        String visibility,
        ObjectQueryRequest query
) {
}
