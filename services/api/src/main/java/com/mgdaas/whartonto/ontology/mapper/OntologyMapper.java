package com.mgdaas.whartonto.ontology.mapper;

import com.mgdaas.whartonto.ontology.model.CanvasLayout;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Mapper
public interface OntologyMapper {
    List<OntologyObjectType> findObjectTypes(@Param("projectId") UUID projectId);

    Optional<OntologyObjectType> findObjectType(@Param("projectId") UUID projectId, @Param("objectTypeId") UUID objectTypeId);

    Optional<OntologyObjectType> findObjectTypeByCode(@Param("projectId") UUID projectId, @Param("code") String code);

    UUID lockObjectType(@Param("projectId") UUID projectId, @Param("objectTypeId") UUID objectTypeId);

    void insertObjectType(OntologyObjectType objectType);

    int updateObjectType(OntologyObjectType objectType);

    int deleteObjectType(@Param("projectId") UUID projectId, @Param("objectTypeId") UUID objectTypeId);

    int countProperties(@Param("objectTypeId") UUID objectTypeId);

    int countLinksByObjectType(@Param("objectTypeId") UUID objectTypeId);

    List<OntologyProperty> findProperties(@Param("projectId") UUID projectId, @Param("objectTypeId") UUID objectTypeId);

    Optional<OntologyProperty> findProperty(@Param("projectId") UUID projectId, @Param("propertyId") UUID propertyId);

    Optional<OntologyProperty> findPropertyByCode(@Param("objectTypeId") UUID objectTypeId, @Param("code") String code);

    List<OntologyProperty> findPropertiesByProject(@Param("projectId") UUID projectId);

    void insertProperty(OntologyProperty property);

    int updateProperty(OntologyProperty property);

    int deleteProperty(@Param("projectId") UUID projectId, @Param("propertyId") UUID propertyId);

    List<OntologyLinkType> findLinkTypes(@Param("projectId") UUID projectId);

    Optional<OntologyLinkType> findLinkType(@Param("projectId") UUID projectId, @Param("linkTypeId") UUID linkTypeId);

    Optional<OntologyLinkType> findLinkTypeByCode(@Param("projectId") UUID projectId, @Param("code") String code);

    void insertLinkType(OntologyLinkType linkType);

    int updateLinkType(OntologyLinkType linkType);

    int deleteLinkType(@Param("projectId") UUID projectId, @Param("linkTypeId") UUID linkTypeId);

    Optional<CanvasLayout> findCanvasLayout(@Param("projectId") UUID projectId);

    void insertCanvasLayout(CanvasLayout canvasLayout);

    int updateCanvasLayout(CanvasLayout canvasLayout);
}
