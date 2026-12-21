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
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.api.ObjectRecordSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.ObjectQueryValidator;
import com.mgdaas.whartonto.runtime.query.PostgresObjectQueryExecutor;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import com.mgdaas.whartonto.runtime.search.ObjectSearchException;
import com.mgdaas.whartonto.runtime.search.ObjectSearchGateway;
import com.mgdaas.whartonto.runtime.search.ObjectSearchProperties;
import com.mgdaas.whartonto.runtime.search.SearchCandidates;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

@Service
public class AdvancedObjectQueryService {
    private final ProjectAuthorizationService authorization;
    private final ObjectQueryValidator validator;
    private final PostgresObjectQueryExecutor fallback;
    private final ObjectSearchGateway searchGateway;
    private final ObjectSearchProperties searchProperties;
    private final RuntimeMapper runtimeMapper;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final PropertyOutputSanitizer propertySanitizer;
    private final ObjectMapper objectMapper;

    public AdvancedObjectQueryService(ProjectAuthorizationService authorization, ObjectQueryValidator validator,
                                      PostgresObjectQueryExecutor fallback, ObjectSearchGateway searchGateway,
                                      ObjectSearchProperties searchProperties, RuntimeMapper runtimeMapper,
                                      DataAccessEvaluator dataAccessEvaluator,
                                      PropertyOutputSanitizer propertySanitizer,
                                      ObjectMapper objectMapper) {
        this.authorization = authorization;
        this.validator = validator;
        this.fallback = fallback;
        this.searchGateway = searchGateway;
        this.searchProperties = searchProperties;
        this.runtimeMapper = runtimeMapper;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.propertySanitizer = propertySanitizer;
        this.objectMapper = objectMapper;
    }

    @Transactional(readOnly = true)
    public ObjectPage search(UUID projectId, ObjectQueryRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        return execute(validator.validate(projectId, request));
    }

    /**
     * WHONTO-38 Task 4/5：行过滤 + 出口属性遮蔽。
     * 入口完成全部判定：类型可见性（deny ⇒ ONTOLOGY_OBJECT_TYPE_NOT_FOUND）、
     * 行过滤（受限用户直接走 PG fallback 谓词注入，保证 total 与不可见行"物理不存在"
     * 语义一致；OpenSearch 仅服务行过滤直通的用户）、出口统一遮蔽两条执行路径。
     */
    @Transactional(readOnly = true)
    public ObjectPage execute(ValidatedObjectQuery query) {
        DataAccessProfile profile = dataAccessEvaluator.profile(query.projectId(), CurrentUserContext.requireUserId());
        if (!profile.typeVisible(query.objectTypeId())) {
            // OBJECT_TYPE_DENY 只隐藏数据面：与"类型不存在"对外不可区分（同 ObjectQueryService.rowFilter）
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        RowVisibilityFilter.Fragment filter = RowVisibilityFilter.sqlFragment(profile).orElse(null);
        // WHONTO-38 Task 5 评审修正：OpenSearch 的 total 含其他页上的不可见行，受限用户在
        // 全可见页会看到未过滤 total 且随降级翻转 ⇒ rowFilterNeeded（filter != null）时
        // 禁用 OpenSearch 子路径，直接走 PG fallback（文本+where+可见性同源计数；
        // spec §5.5 接受受限用户的 PG-fallback 延迟）。
        if (filter != null) {
            return maskIfNecessary(fallback.search(query, filter), profile);
        }
        return maskIfNecessary(doExecute(query), profile);
    }

    private ObjectPage maskIfNecessary(ObjectPage page, DataAccessProfile profile) {
        if (profile.unrestricted() || profile.propertyViewDenyCodes().isEmpty()) {
            return page;
        }
        List<ObjectRecordSummary> masked = page.items().stream()
                .map(item -> new ObjectRecordSummary(
                        item.id(), item.objectTypeId(), item.primaryKey(), item.objectKey(),
                        propertySanitizer.sanitizeProperties(item.properties(), profile),
                        item.objectVersion(), item.ontologyVersionId(), item.sourceVersion(),
                        item.createdAt(), item.updatedAt()
                ))
                .toList();
        return new ObjectPage(masked, page.page(), page.size(), page.totalElements(), page.totalPages());
    }

    /** 行过滤直通（admin/零配置/全集 clearance）专属：gateway 关闭/候选 mismatch/网关异常时降级 PG（filter=null 直通）。 */
    private ObjectPage doExecute(ValidatedObjectQuery query) {
        if (!searchProperties.isEnabled()) {
            return fallback.search(query);
        }
        try {
            SearchCandidates candidates = searchGateway.search(query);
            if (candidates.objectIds().isEmpty()) {
                return new ObjectPage(List.of(), query.page(), query.size(), 0, 0);
            }
            Map<UUID, ObjectRecord> active = new LinkedHashMap<>();
            runtimeMapper.findObjectsByIds(query.projectId(), candidates.objectIds()).stream()
                    .filter(record -> query.objectTypeId().equals(record.getObjectTypeId()))
                    .forEach(record -> active.put(record.getId(), record));
            if (active.size() != candidates.objectIds().size()
                    || active.values().stream().anyMatch(record -> !fallback.matchesRecord(query, record))) {
                return fallback.search(query);
            }
            List<ObjectRecordSummary> items = candidates.objectIds().stream()
                    .map(active::get).filter(java.util.Objects::nonNull).map(this::summary).toList();
            long total = Math.max(items.size(), candidates.total());
            int pages = total == 0 ? 0 : (int) (((total - 1) / query.size()) + 1);
            return new ObjectPage(items, query.page(), query.size(), total, pages);
        } catch (ObjectSearchException exception) {
            return fallback.search(query);
        }
    }

    public ValidatedObjectQuery validate(UUID projectId, ObjectQueryRequest request) {
        authorization.requirePermission(projectId, ProjectPermission.OBJECT_EXPLORE);
        return validator.validate(projectId, request);
    }

    private ObjectRecordSummary summary(ObjectRecord record) {
        return new ObjectRecordSummary(
                record.getId(), record.getObjectTypeId(), record.getPrimaryKey(),
                ObjectQueryService.encodeObjectKey(record.getPrimaryKey()), read(record.getEffectiveProperties()),
                record.getObjectVersion(), record.getOntologyVersionId(), record.getSourceVersion(),
                record.getCreatedAt(), record.getUpdatedAt()
        );
    }

    private JsonNode read(String value) {
        try {
            return objectMapper.readTree(value == null ? "{}" : value);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored object properties are invalid", exception);
        }
    }
}
