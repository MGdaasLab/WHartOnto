package com.mgdaas.whartonto.ontology.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.Collection;
import java.util.UUID;

@Mapper
public interface OntologyReferenceMapper {
    int countLinkMappingsByLinkType(@Param("linkTypeId") UUID linkTypeId);

    int countMappingDraftLinksByLinkType(@Param("linkTypeId") UUID linkTypeId);

    int countObjectLinksByLinkType(@Param("linkTypeId") UUID linkTypeId);

    int countUnresolvedObjectLinksByLinkType(@Param("linkTypeId") UUID linkTypeId);

    int countObjectLinkChangeLogsByLinkType(@Param("linkTypeId") UUID linkTypeId);

    int countLinkMappingsByIdentityProperty(@Param("propertyId") UUID propertyId);

    int countMappingDraftFieldsByProperty(@Param("propertyId") UUID propertyId);

    int countMappingDraftLinksByIdentityProperty(@Param("propertyId") UUID propertyId);

    int countObjectPropertyEditsByProperty(@Param("propertyId") UUID propertyId);

    int countRemainingLinkTypesByObjectType(
            @Param("objectTypeId") UUID objectTypeId,
            @Param("excludedLinkTypeIds") Collection<UUID> excludedLinkTypeIds
    );

    int countLinkMappingsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countMappingDraftLinksByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countMappingDraftFieldsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countFunnelRunsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countFunnelRunLinkCandidatesByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countObjectRecordsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countObjectSourceStatesByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countObjectPropertyContributionsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countObjectLinksByObjectTypeMapping(@Param("objectTypeId") UUID objectTypeId);

    int countObjectLinkSourceStatesByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countUnresolvedObjectLinksByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countObjectPropertyEditsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countObjectSetsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countActionTypesByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countAnalysisContextsByObjectType(@Param("objectTypeId") UUID objectTypeId);

    int countQuiverDashboardsByObjectType(@Param("objectTypeId") UUID objectTypeId);
}
