package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.OntologyMappingField;

import java.util.UUID;

public record MappingFieldSummary(
        UUID id,
        UUID sourceFieldId,
        UUID targetPropertyId,
        String fieldRole,
        String transformExpression
) {
    public static MappingFieldSummary from(OntologyMappingField field) {
        return new MappingFieldSummary(
                field.getId(),
                field.getSourceFieldId(),
                field.getTargetPropertyId(),
                field.getFieldRole(),
                field.getTransformExpression()
        );
    }
}
