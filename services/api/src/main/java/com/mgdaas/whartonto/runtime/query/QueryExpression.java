package com.mgdaas.whartonto.runtime.query;

import com.fasterxml.jackson.databind.JsonNode;

import java.util.List;

public record QueryExpression(
        String kind,
        String operator,
        String property,
        JsonNode value,
        List<QueryExpression> children
) {
}
