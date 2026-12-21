package com.mgdaas.whartonto.integration.api;

import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;

import java.util.UUID;

public record LinkMappingSummary(
        UUID id,
        UUID linkTypeId,
        UUID sourceFieldId,
        String direction,
        UUID referencedObjectTypeId,
        UUID referencedIdentityPropertyId,
        String orphanPolicy
) {
    public static LinkMappingSummary from(OntologyLinkMapping mapping) {
        return new LinkMappingSummary(
                mapping.getId(), mapping.getLinkTypeId(), mapping.getSourceFieldId(), mapping.getDirection(),
                mapping.getReferencedObjectTypeId(), mapping.getReferencedIdentityPropertyId(), mapping.getOrphanPolicy()
        );
    }
}
