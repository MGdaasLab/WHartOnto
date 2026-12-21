package com.mgdaas.whartonto.runtime.query;

import java.util.List;
import java.util.UUID;

public record ObjectQueryRequest(
        UUID objectTypeId,
        String text,
        QueryExpression where,
        List<QuerySort> sort,
        Integer page,
        Integer size
) {
}
