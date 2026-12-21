package com.mgdaas.whartonto.runtime.service;

import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.ontology.model.OntologyVersion;
import com.mgdaas.whartonto.runtime.model.DatasetVersion;

import java.util.List;

public record FunnelPreflight(
        DatasetVersion datasetVersion,
        OntologyMapping mapping,
        OntologyObjectType objectType,
        OntologyVersion ontologyVersion,
        List<OntologyMappingField> mappingFields,
        List<DataField> sourceFields,
        List<OntologyProperty> targetProperties,
        List<OntologyLinkMapping> linkMappings,
        List<DataField> linkSourceFields,
        DataField operationField
) {
    public FunnelPreflight(
            DatasetVersion datasetVersion,
            OntologyMapping mapping,
            OntologyObjectType objectType,
            OntologyVersion ontologyVersion,
            List<OntologyMappingField> mappingFields,
            List<DataField> sourceFields,
            List<OntologyProperty> targetProperties,
            List<OntologyLinkMapping> linkMappings,
            List<DataField> linkSourceFields
    ) {
        this(
                datasetVersion, mapping, objectType, ontologyVersion, mappingFields,
                sourceFields, targetProperties, linkMappings, linkSourceFields, null
        );
    }
}
