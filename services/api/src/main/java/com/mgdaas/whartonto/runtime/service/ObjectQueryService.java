package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.PropertyOutputSanitizer;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.api.ObjectLinkPage;
import com.mgdaas.whartonto.runtime.api.ObjectLinkSummary;
import com.mgdaas.whartonto.runtime.api.ObjectRecordSummary;
import com.mgdaas.whartonto.runtime.api.ObjectPropertyLineageSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.model.ObjectLinkRow;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

@Service
public class ObjectQueryService {
    private final RuntimeMapper runtimeMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService authorization;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final PropertyOutputSanitizer propertySanitizer;
    private final ObjectMapper objectMapper;

    public ObjectQueryService(
            RuntimeMapper runtimeMapper,
            OntologyMapper ontologyMapper,
            ProjectAuthorizationService authorization,
            DataAccessEvaluator dataAccessEvaluator,
            PropertyOutputSanitizer propertySanitizer,
            ObjectMapper objectMapper
    ) {
        this.runtimeMapper = runtimeMapper;
        this.ontologyMapper = ontologyMapper;
        this.authorization = authorization;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.propertySanitizer = propertySanitizer;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ObjectPage list(UUID projectId, UUID objectTypeId, int page, int size) {
        RowFilterContext context = rowFilter(projectId, objectTypeId);
        long total = runtimeMapper.countObjects(projectId, objectTypeId, context.fragment());
        long offset;
        try {
            offset = Math.multiplyExact((long) page, size);
        } catch (ArithmeticException exception) {
            throw new AppException("OBJECT_PAGE_INVALID", "Object page is too large");
        }
        List<ObjectRecordSummary> items = runtimeMapper.findObjectPage(projectId, objectTypeId, size, offset, context.fragment()).stream()
                .map(record -> summary(record, context.profile()))
                .toList();
        int totalPages = total == 0
                ? 0
                : (int) Math.min(Integer.MAX_VALUE, ((total - 1) / size) + 1);
        return new ObjectPage(items, page, size, total, totalPages);
    }

    @Transactional(readOnly = true)
    public ObjectRecordSummary get(UUID projectId, UUID objectTypeId, String objectKey) {
        RowFilterContext context = rowFilter(projectId, objectTypeId);
        String primaryKey = decodeObjectKey(objectKey);
        ObjectRecord record = runtimeMapper.findObject(projectId, objectTypeId, primaryKey, context.fragment())
                .orElseThrow(() -> new AppException("OBJECT_RECORD_NOT_FOUND", "Object record not found"));
        return summary(record, context.profile());
    }

    @Transactional(readOnly = true)
    public List<ObjectPropertyLineageSummary> lineage(UUID projectId, UUID objectTypeId, String objectKey) {
        RowFilterContext context = rowFilter(projectId, objectTypeId);
        String primaryKey = decodeObjectKey(objectKey);
        ObjectRecord record = runtimeMapper.findObject(projectId, objectTypeId, primaryKey, context.fragment())
                .orElseThrow(() -> new AppException("OBJECT_RECORD_NOT_FOUND", "Object record not found"));
        return runtimeMapper.findObjectPropertyContributions(record.getId()).stream()
                .map(contribution -> new ObjectPropertyLineageSummary(
                        contribution.getPropertyCode(),
                        lineageValue(contribution.getPropertyCode(), contribution.getValueJson(), context.profile()),
                        contribution.getMappingId(),
                        contribution.getSourceVersion(),
                        contribution.getSourceRunId(),
                        contribution.getSourcePriority(),
                        contribution.getConflictPolicy(),
                        contribution.isWinner()
                ))
                .toList();
    }

    @Transactional(readOnly = true)
    public ObjectLinkPage links(
            UUID projectId,
            UUID objectTypeId,
            String objectKey,
            String directionValue,
            UUID linkTypeId,
            int page,
            int size
    ) {
        RowFilterContext context = rowFilter(projectId, objectTypeId);
        String primaryKey = decodeObjectKey(objectKey);
        ObjectRecord source = runtimeMapper.findObject(projectId, objectTypeId, primaryKey, context.fragment())
                .orElseThrow(() -> new AppException("OBJECT_RECORD_NOT_FOUND", "Object record not found"));
        String direction = directionValue == null ? "BOTH" : directionValue.trim().toUpperCase(Locale.ROOT);
        if (!Set.of("BOTH", "OUTGOING", "INCOMING").contains(direction)) {
            throw new AppException("OBJECT_LINK_DIRECTION_INVALID", "Object link direction is invalid");
        }
        if (linkTypeId != null) {
            ontologyMapper.findLinkType(projectId, linkTypeId)
                    .orElseThrow(() -> new AppException("ONTOLOGY_LINK_TYPE_NOT_FOUND", "Link type not found"));
        }
        long offset;
        try {
            offset = Math.multiplyExact((long) page, size);
        } catch (ArithmeticException exception) {
            throw new AppException("OBJECT_PAGE_INVALID", "Object page is too large");
        }
        long total = runtimeMapper.countObjectLinks(projectId, source.getId(), direction, linkTypeId, context.fragment());
        List<ObjectLinkSummary> items = runtimeMapper.findObjectLinkPage(
                        projectId, source.getId(), direction, linkTypeId, size, offset, context.fragment()
                ).stream()
                .map(row -> linkSummary(row, context.profile()))
                .toList();
        int totalPages = total == 0 ? 0 : (int) Math.min(Integer.MAX_VALUE, ((total - 1) / size) + 1);
        return new ObjectLinkPage(items, page, size, total, totalPages);
    }

    public static String encodeObjectKey(String primaryKey) {
        return Base64.getUrlEncoder().withoutPadding()
                .encodeToString(primaryKey.getBytes(StandardCharsets.UTF_8));
    }

    /**
     * WHONTO-38：读路径统一入口——权限校验 + 本体存在性 + 数据面类型隐藏 + 行过滤谓词。
     * OBJECT_TYPE_DENY 只隐藏数据面：这里复用 ONTOLOGY_OBJECT_TYPE_NOT_FOUND，
     * 与"类型不存在"对外不可区分。
     * 行过滤与属性遮蔽共用同一 profile：调用方须把 profile 透传到出口构造点。
     */
    private RowFilterContext rowFilter(UUID projectId, UUID objectTypeId) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        ontologyMapper.findObjectType(projectId, objectTypeId)
                .orElseThrow(() -> new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found"));
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, CurrentUserContext.requireUserId());
        if (!profile.typeVisible(objectTypeId)) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        return new RowFilterContext(RowVisibilityFilter.sqlFragment(profile).orElse(null), profile);
    }

    /** 行过滤谓词 + 数据访问画像：出口遮蔽与行过滤同源。 */
    record RowFilterContext(RowVisibilityFilter.Fragment fragment, DataAccessProfile profile) {
    }

    private ObjectRecordSummary summary(ObjectRecord record, DataAccessProfile profile) {
        return new ObjectRecordSummary(
                record.getId(),
                record.getObjectTypeId(),
                record.getPrimaryKey(),
                encodeObjectKey(record.getPrimaryKey()),
                propertySanitizer.sanitizeProperties(properties(record.getEffectiveProperties()), profile),
                record.getObjectVersion(),
                record.getOntologyVersionId(),
                record.getSourceVersion(),
                record.getCreatedAt(),
                record.getUpdatedAt()
        );
    }

    private ObjectLinkSummary linkSummary(ObjectLinkRow row, DataAccessProfile profile) {
        return new ObjectLinkSummary(
                row.getLinkId(),
                row.getLinkTypeId(),
                row.getDirection(),
                new ObjectRecordSummary(
                        row.getNeighborId(),
                        row.getNeighborObjectTypeId(),
                        row.getNeighborPrimaryKey(),
                        encodeObjectKey(row.getNeighborPrimaryKey()),
                        propertySanitizer.sanitizeProperties(properties(row.getNeighborProperties()), profile),
                        row.getNeighborObjectVersion(),
                        row.getNeighborOntologyVersionId(),
                        row.getNeighborSourceVersion(),
                        row.getNeighborCreatedAt(),
                        row.getNeighborUpdatedAt()
                )
        );
    }

    private String decodeObjectKey(String objectKey) {
        try {
            if (objectKey == null || objectKey.isBlank()) {
                throw new IllegalArgumentException("Blank key");
            }
            byte[] decoded = Base64.getUrlDecoder().decode(objectKey);
            String primaryKey = new String(decoded, StandardCharsets.UTF_8);
            if (primaryKey.isBlank()
                    || !objectKey.equals(encodeObjectKey(primaryKey))
                    || !Arrays.equals(decoded, primaryKey.getBytes(StandardCharsets.UTF_8))) {
                throw new IllegalArgumentException("Non-canonical key");
            }
            return primaryKey;
        } catch (IllegalArgumentException exception) {
            throw new AppException("OBJECT_KEY_INVALID", "Object key is invalid");
        }
    }

    private JsonNode properties(String json) {
        try {
            return objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored object properties are invalid", exception);
        }
    }

    private JsonNode lineageValue(String propertyCode, String json, DataAccessProfile profile) {
        JsonNode parsed;
        try {
            parsed = objectMapper.readTree(json);
        } catch (JsonProcessingException exception) {
            parsed = objectMapper.getNodeFactory().textNode(json);
        }
        // 解析失败的兜底文本同样要过遮蔽：deny code 的贡献值不允许以任何形态外泄
        return propertySanitizer.sanitizeLineageValue(propertyCode, parsed, profile);
    }
}
