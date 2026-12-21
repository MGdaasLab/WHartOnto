package com.mgdaas.whartonto.integration.service;

import com.mgdaas.whartonto.integration.api.MappingValidationResponse;
import com.mgdaas.whartonto.integration.mapper.IntegrationMapper;
import com.mgdaas.whartonto.integration.model.DataField;
import com.mgdaas.whartonto.integration.model.OntologyLinkMapping;
import com.mgdaas.whartonto.integration.model.OntologyMapping;
import com.mgdaas.whartonto.integration.model.OntologyMappingField;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyLinkType;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class MappingValidationService {
    private final IntegrationMapper integrationMapper;
    private final OntologyMapper ontologyMapper;

    public MappingValidationService(IntegrationMapper integrationMapper, OntologyMapper ontologyMapper) {
        this.integrationMapper = integrationMapper;
        this.ontologyMapper = ontologyMapper;
    }

    public MappingValidationResponse validate(
            UUID projectId,
            OntologyMapping mapping,
            List<OntologyMappingField> fields,
            List<OntologyLinkMapping> linkMappings
    ) {
        List<String> errors = new ArrayList<>();
        if (fields.stream().noneMatch(field -> "PRIMARY_KEY".equals(field.getFieldRole()))) {
            errors.add("至少需要一个主键字段映射");
        }

        Set<UUID> targetPropertyIds = new HashSet<>();
        for (OntologyMappingField field : fields) {
            if (!targetPropertyIds.add(field.getTargetPropertyId())) {
                errors.add("同一个本体属性不能重复映射: " + field.getTargetPropertyId());
            }
            validateDatasetFieldPair(projectId, mapping, field, errors);
        }
        for (OntologyLinkMapping linkMapping : linkMappings) {
            validateLinkMapping(projectId, mapping, linkMapping, errors);
        }
        return new MappingValidationResponse(errors.isEmpty(), errors);
    }

    private void validateLinkMapping(
            UUID projectId,
            OntologyMapping mapping,
            OntologyLinkMapping linkMapping,
            List<String> errors
    ) {
        DataField sourceField = integrationMapper.findField(projectId, linkMapping.getSourceFieldId()).orElse(null);
        if (sourceField == null
                || !mapping.getDatasetId().equals(sourceField.getDatasetId())
                || !mapping.getSchemaSnapshotId().equals(sourceField.getSchemaSnapshotId())) {
            errors.add("关系源字段不属于映射数据集版本: " + linkMapping.getSourceFieldId());
        }
        OntologyLinkType linkType = ontologyMapper.findLinkType(projectId, linkMapping.getLinkTypeId()).orElse(null);
        if (linkType == null) {
            errors.add("关系类型不存在: " + linkMapping.getLinkTypeId());
            return;
        }
        UUID expectedReferencedObjectTypeId;
        if ("OUTGOING".equals(linkMapping.getDirection())) {
            if (!mapping.getObjectTypeId().equals(linkType.getSourceObjectTypeId())) {
                errors.add("映射对象类型不是关系类型的源端点: " + linkType.getCode());
                return;
            }
            expectedReferencedObjectTypeId = linkType.getTargetObjectTypeId();
        } else if ("INCOMING".equals(linkMapping.getDirection())) {
            if (!mapping.getObjectTypeId().equals(linkType.getTargetObjectTypeId())) {
                errors.add("映射对象类型不是关系类型的目标端点: " + linkType.getCode());
                return;
            }
            expectedReferencedObjectTypeId = linkType.getSourceObjectTypeId();
        } else {
            errors.add("关系映射方向不支持: " + linkMapping.getDirection());
            return;
        }
        if (!expectedReferencedObjectTypeId.equals(linkMapping.getReferencedObjectTypeId())) {
            errors.add("关系映射引用对象类型不匹配: " + linkType.getCode());
            return;
        }
        OntologyObjectType referencedObjectType = ontologyMapper.findObjectType(projectId, expectedReferencedObjectTypeId).orElse(null);
        OntologyProperty identityProperty = referencedObjectType == null
                ? null
                : ontologyMapper.findPropertyByCode(expectedReferencedObjectTypeId, referencedObjectType.getPrimaryKeyProperty()).orElse(null);
        if (identityProperty == null || !identityProperty.getId().equals(linkMapping.getReferencedIdentityPropertyId())) {
            errors.add("关系映射引用身份属性不匹配: " + linkType.getCode());
        }
        if (sourceField != null && !isScalarReferenceType(sourceField.getDataType())) {
            errors.add("关系引用字段必须是标量类型: " + sourceField.getCode());
        } else if (identityProperty != null && !isScalarReferenceType(identityProperty.getDataType())) {
            errors.add("关系目标身份属性必须是标量类型: " + identityProperty.getCode());
        } else if (sourceField != null
                && identityProperty != null
                && !isCompatible(sourceField.getDataType(), identityProperty.getDataType())) {
            errors.add("关系引用字段 %s 类型 %s 与目标身份属性 %s 类型 %s 不兼容".formatted(
                    sourceField.getCode(),
                    sourceField.getDataType(),
                    identityProperty.getCode(),
                    identityProperty.getDataType()
            ));
        }
        if (!"DEFER".equals(linkMapping.getOrphanPolicy())) {
            errors.add("关系孤儿策略不支持: " + linkMapping.getOrphanPolicy());
        }
    }

    private void validateDatasetFieldPair(
            UUID projectId,
            OntologyMapping mapping,
            OntologyMappingField mappingField,
            List<String> errors
    ) {
        DataField sourceField = integrationMapper.findField(projectId, mappingField.getSourceFieldId()).orElse(null);
        OntologyProperty targetProperty = ontologyMapper.findProperty(projectId, mappingField.getTargetPropertyId()).orElse(null);
        if (sourceField == null) {
            errors.add("源字段不存在: " + mappingField.getSourceFieldId());
            return;
        }
        if (targetProperty == null) {
            errors.add("目标属性不存在: " + mappingField.getTargetPropertyId());
            return;
        }
        if (!mapping.getDatasetId().equals(sourceField.getDatasetId())) {
            errors.add("源字段不属于映射数据集: " + sourceField.getCode());
            return;
        }
        if (!mapping.getSchemaSnapshotId().equals(sourceField.getSchemaSnapshotId())) {
            errors.add("源字段不属于映射 Schema 快照: " + sourceField.getCode());
            return;
        }
        if (!mapping.getObjectTypeId().equals(targetProperty.getObjectTypeId())) {
            errors.add("目标属性不属于映射对象类型: " + targetProperty.getCode());
            return;
        }
        if (!isCompatible(sourceField.getDataType(), targetProperty.getDataType())) {
            errors.add("字段 %s 类型 %s 与目标属性 %s 类型 %s 不兼容".formatted(
                    sourceField.getCode(),
                    sourceField.getDataType(),
                    targetProperty.getCode(),
                    targetProperty.getDataType()
            ));
        }
    }

    public static boolean isCompatible(String sourceType, String targetType) {
        String source = normalizeType(sourceType);
        String target = normalizeType(targetType);
        return switch (target) {
            case "string", "json" -> true;
            case "number" -> Set.of(
                    "number", "numeric", "integer", "int", "bigint", "smallint",
                    "decimal", "double", "real", "long", "float"
            ).contains(source);
            case "boolean" -> Set.of("boolean", "bool").contains(source);
            case "date", "datetime" -> Set.of("date", "datetime", "timestamp").contains(source);
            case "enum" -> Set.of("string", "varchar", "char", "text", "enum").contains(source);
            default -> source.equals(target);
        };
    }

    public static boolean isScalarReferenceType(String value) {
        return Set.of(
                "string", "varchar", "char", "text", "enum", "uuid",
                "number", "numeric", "integer", "int", "bigint", "smallint",
                "decimal", "double", "real", "long", "float",
                "boolean", "bool", "date", "datetime", "timestamp"
        ).contains(normalizeType(value));
    }

    private static String normalizeType(String value) {
        return value == null ? "" : value.trim().toLowerCase(Locale.ROOT);
    }
}
