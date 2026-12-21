package com.mgdaas.whartonto.runtime.query;

import com.mgdaas.whartonto.ontology.model.OntologyProperty;

import java.util.List;
import java.util.Map;
import java.util.UUID;

public record ValidatedObjectQuery(
        UUID projectId,
        UUID objectTypeId,
        String text,
        QueryExpression where,
        List<QuerySort> sort,
        int page,
        int size,
        Map<String, OntologyProperty> properties
) {
    public long offset() {
        return (long) page * size;
    }
}
