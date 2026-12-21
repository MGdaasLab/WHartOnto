package com.mgdaas.whartonto.analysis.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.analysis.api.QuiverDashboardSummary;
import com.mgdaas.whartonto.analysis.api.SaveQuiverDashboardRequest;
import com.mgdaas.whartonto.analysis.mapper.AnalysisMapper;
import com.mgdaas.whartonto.analysis.model.QuiverDashboard;
import com.mgdaas.whartonto.audit.service.AuditEventService;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.model.ProjectRole;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
public class QuiverDashboardService {
    private static final Set<String> CARD_TYPES = Set.of("KPI", "TREND", "BREAKDOWN", "SOURCE_MATRIX");
    private static final Set<String> METRIC_AGGS = Set.of("COUNT", "SUM", "AVG", "CONDITIONAL_COUNT");
    private static final Set<String> NUMERIC_TYPES = Set.of("integer", "long", "number", "decimal", "float", "double");
    private static final Set<String> DATE_TYPES = Set.of("date", "datetime", "timestamp");
    private static final Set<String> DIMENSION_TYPES = Set.of("string", "text", "enum", "boolean");
    private static final Set<String> INTERVALS = Set.of("DAY", "WEEK", "MONTH");
    private static final Set<String> RANGES = Set.of("7d", "30d", "90d", "qtd");
    private static final int MAX_CARDS = 12;

    private final AnalysisMapper analysisMapper;
    private final OntologyMapper ontologyMapper;
    private final ProjectAuthorizationService authorization;
    private final DataAccessEvaluator dataAccessEvaluator;
    private final AuditEventService audit;
    private final ObjectMapper objectMapper;

    public QuiverDashboardService(AnalysisMapper analysisMapper, OntologyMapper ontologyMapper,
                                  ProjectAuthorizationService authorization,
                                  DataAccessEvaluator dataAccessEvaluator, AuditEventService audit,
                                  ObjectMapper objectMapper) {
        this.analysisMapper = analysisMapper;
        this.ontologyMapper = ontologyMapper;
        this.authorization = authorization;
        this.dataAccessEvaluator = dataAccessEvaluator;
        this.audit = audit;
        this.objectMapper = objectMapper;
    }

    @Transactional
    public QuiverDashboardSummary create(UUID projectId, SaveQuiverDashboardRequest request) {
        UUID userId = requireAccess(projectId);
        ValidatedDashboard validated = validate(projectId, request);
        validateCardPropertyAccessibility(projectId, userId, request);
        QuiverDashboard dashboard = new QuiverDashboard();
        dashboard.setId(UUID.randomUUID());
        dashboard.setProjectId(projectId);
        dashboard.setName(validated.name());
        dashboard.setDescription(validated.description());
        dashboard.setObjectTypeId(request.objectTypeId());
        dashboard.setParamsJson(write(request.params()));
        dashboard.setCardsJson(write(request.cards()));
        dashboard.setOwnerId(userId);
        dashboard.setVisibility(validated.visibility());
        dashboard.setVersion(1);
        LocalDateTime now = LocalDateTime.now();
        dashboard.setCreatedAt(now);
        dashboard.setUpdatedAt(now);
        try {
            analysisMapper.insertQuiverDashboard(dashboard);
        } catch (DataIntegrityViolationException exception) {
            throw new AppException("QUIVER_DASHBOARD_NAME_EXISTS", "A dashboard with this name already exists");
        }
        audit.record(projectId, userId, "QUIVER_DASHBOARD_SAVED", "quiver_dashboard",
                dashboard.getId().toString(), "{\"name\":\"" + validated.name() + "\"}");
        return summary(dashboard);
    }

    @Transactional(readOnly = true)
    public List<QuiverDashboardSummary> list(UUID projectId) {
        UUID userId = requireAccess(projectId);
        return analysisMapper.findVisibleQuiverDashboards(projectId, userId).stream()
                .map(this::summary)
                .toList();
    }

    @Transactional(readOnly = true)
    public QuiverDashboardSummary get(UUID projectId, UUID id) {
        requireAccess(projectId);
        return summary(visible(projectId, id));
    }

    @Transactional
    public QuiverDashboardSummary update(UUID projectId, UUID id, SaveQuiverDashboardRequest request) {
        UUID userId = requireAccess(projectId);
        ValidatedDashboard validated = validate(projectId, request);
        validateCardPropertyAccessibility(projectId, userId, request);
        QuiverDashboard existing = analysisMapper.findQuiverDashboard(projectId, id)
                .orElseThrow(() -> new AppException("QUIVER_DASHBOARD_NOT_FOUND", "Dashboard not found"));
        if (!userId.equals(existing.getOwnerId())) {
            throw new AppException("PROJECT_FORBIDDEN", "Only the owner can update this dashboard");
        }
        if (request.version() == null || request.version() != existing.getVersion()) {
            throw new AppException("QUIVER_DASHBOARD_VERSION_CONFLICT", "Dashboard was modified concurrently");
        }
        QuiverDashboard updated = new QuiverDashboard();
        updated.setId(existing.getId());
        updated.setProjectId(projectId);
        updated.setName(validated.name());
        updated.setDescription(validated.description());
        updated.setObjectTypeId(request.objectTypeId());
        updated.setParamsJson(write(request.params()));
        updated.setCardsJson(write(request.cards()));
        updated.setOwnerId(existing.getOwnerId());
        updated.setVisibility(validated.visibility());
        updated.setVersion(existing.getVersion() + 1);
        updated.setExpectedVersion(existing.getVersion());
        updated.setUpdatedAt(LocalDateTime.now());
        int rows;
        try {
            rows = analysisMapper.updateQuiverDashboard(updated);
        } catch (DataIntegrityViolationException exception) {
            throw new AppException("QUIVER_DASHBOARD_NAME_EXISTS", "A dashboard with this name already exists");
        }
        if (rows == 0) {
            throw new AppException("QUIVER_DASHBOARD_VERSION_CONFLICT", "Dashboard was modified concurrently");
        }
        audit.record(projectId, userId, "QUIVER_DASHBOARD_SAVED", "quiver_dashboard",
                id.toString(), "{\"name\":\"" + validated.name() + "\"}");
        return summary(analysisMapper.findQuiverDashboard(projectId, id).orElse(existing));
    }

    @Transactional
    public void delete(UUID projectId, UUID id) {
        UUID userId = requireAccess(projectId);
        QuiverDashboard existing = analysisMapper.findQuiverDashboard(projectId, id)
                .orElseThrow(() -> new AppException("QUIVER_DASHBOARD_NOT_FOUND", "Dashboard not found"));
        ProjectRole role = authorization.roleFor(projectId, userId);
        if (!userId.equals(existing.getOwnerId()) && role != ProjectRole.PROJECT_ADMIN) {
            throw new AppException("PROJECT_FORBIDDEN", "Only the owner or a project administrator can delete this dashboard");
        }
        analysisMapper.deleteQuiverDashboard(projectId, id);
        audit.record(projectId, userId, "QUIVER_DASHBOARD_DELETED", "quiver_dashboard", id.toString(), "{}");
    }

    record ValidatedDashboard(String name, String description, String visibility) {
    }

    private ValidatedDashboard validate(UUID projectId, SaveQuiverDashboardRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()
                || request.name().trim().length() > 255) {
            throw new AppException("QUIVER_DASHBOARD_NAME_INVALID", "Dashboard name is required and must not exceed 255 characters");
        }
        String visibility = upper(request.visibility());
        if (!List.of("PRIVATE", "PROJECT").contains(visibility)) {
            throw new AppException("QUIVER_DASHBOARD_REQUEST_INVALID", "Visibility must be PRIVATE or PROJECT");
        }
        if (request.objectTypeId() == null) {
            throw new AppException("QUIVER_DASHBOARD_REQUEST_INVALID", "objectTypeId is required");
        }
        if (ontologyMapper.findObjectType(projectId, request.objectTypeId()).isEmpty()) {
            throw new AppException("ONTOLOGY_OBJECT_TYPE_NOT_FOUND", "Object type not found");
        }
        Map<String, OntologyProperty> properties = ontologyMapper.findProperties(projectId, request.objectTypeId())
                .stream().collect(Collectors.toMap(OntologyProperty::getCode, p -> p, (a, b) -> a));
        validateParams(request.params(), properties);
        validateCards(request.cards(), properties);
        String description = request.description() == null || request.description().isBlank()
                ? null : request.description().trim();
        if (description != null && description.length() > 1000) {
            throw new AppException("QUIVER_DASHBOARD_REQUEST_INVALID", "Description must not exceed 1000 characters");
        }
        return new ValidatedDashboard(request.name().trim(), description, visibility);
    }

    private void validateParams(JsonNode params, Map<String, OntologyProperty> properties) {
        if (params == null || !params.isObject()) {
            throw new AppException("QUIVER_DASHBOARD_REQUEST_INVALID", "params object is required");
        }
        JsonNode timeWindow = params.get("timeWindow");
        if (timeWindow != null && !timeWindow.isNull()) {
            String property = text(timeWindow, "property");
            boolean systemTimestamp = "updatedAt".equals(property) || "createdAt".equals(property);
            OntologyProperty declared = properties.get(property);
            if (!systemTimestamp && (declared == null || !DATE_TYPES.contains(dataType(declared)))) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "timeWindow.property must be a date property or updatedAt/createdAt");
            }
            if (!INTERVALS.contains(upper(text(timeWindow, "interval")))) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "timeWindow.interval must be DAY, WEEK, or MONTH");
            }
            if (!RANGES.contains(text(timeWindow, "range"))) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "timeWindow.range must be 7d, 30d, 90d, or qtd");
            }
        }
        for (JsonNode filter : iterable(params.get("filters"))) {
            String property = text(filter, "property");
            if (!properties.containsKey(property)) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "filters reference an undeclared property: " + property);
            }
        }
        JsonNode threshold = params.get("threshold");
        if (threshold != null && !threshold.isNull()) {
            String property = text(threshold, "property");
            OntologyProperty declared = properties.get(property);
            if (declared == null || !NUMERIC_TYPES.contains(dataType(declared))) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "threshold.property must be a declared numeric property");
            }
        }
    }

    private void validateCards(JsonNode cards, Map<String, OntologyProperty> properties) {
        if (cards == null || !cards.isArray() || cards.isEmpty()) {
            throw new AppException("QUIVER_DASHBOARD_REQUEST_INVALID", "cards array with at least one card is required");
        }
        if (cards.size() > MAX_CARDS) {
            throw new AppException("QUIVER_DASHBOARD_REQUEST_INVALID", "At most " + MAX_CARDS + " cards are allowed");
        }
        for (JsonNode card : cards) {
            String type = upper(text(card, "type"));
            if (!CARD_TYPES.contains(type)) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "Unknown card type: " + type);
            }
            if (card.hasNonNull("id") && card.get("id").asText().isBlank()) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "Card id must not be blank");
            }
            switch (type) {
                case "KPI" -> validateMetrics(iterable(card.get("metrics")), properties);
                case "TREND" -> {
                    String dateProperty = text(card, "dateProperty");
                    boolean systemTimestamp = "updatedAt".equals(dateProperty) || "createdAt".equals(dateProperty);
                    OntologyProperty declared = properties.get(dateProperty);
                    if (!systemTimestamp && (declared == null || !DATE_TYPES.contains(dataType(declared)))) {
                        throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "TREND dateProperty must be a date property or updatedAt/createdAt");
                    }
                    if (!INTERVALS.contains(upper(text(card, "interval")))) {
                        throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "TREND interval must be DAY, WEEK, or MONTH");
                    }
                    validateMetrics(Collections.singletonList(card.get("metric")), properties);
                }
                case "BREAKDOWN" -> {
                    OntologyProperty declared = properties.get(text(card, "dimension"));
                    if (declared == null || !DIMENSION_TYPES.contains(dataType(declared))) {
                        throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "BREAKDOWN dimension must be a declared string, enum, or boolean property");
                    }
                    validateMetrics(Collections.singletonList(card.get("metric")), properties);
                }
                case "SOURCE_MATRIX" -> { /* display-only card */ }
                default -> throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "Unknown card type: " + type);
            }
        }
    }

    private void validateMetrics(List<JsonNode> metrics, Map<String, OntologyProperty> properties) {
        for (JsonNode metric : metrics) {
            if (metric == null || metric.isNull()) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "Metric must not be null");
            }
            String agg = upper(text(metric, "agg"));
            if (!METRIC_AGGS.contains(agg)) {
                throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "Unknown metric agg: " + agg);
            }
            if (!agg.equals("COUNT")) {
                OntologyProperty declared = properties.get(text(metric, "property"));
                if (declared == null || !NUMERIC_TYPES.contains(dataType(declared))) {
                    throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "Metric property must be a declared numeric property");
                }
            }
            if (agg.equals("CONDITIONAL_COUNT")) {
                if (metric.get("operator") == null || metric.get("value") == null) {
                    throw new AppException("ANALYSIS_CARD_CONFIG_INVALID", "CONDITIONAL_COUNT requires operator and value");
                }
            }
        }
    }

    /**
     * WHONTO-38 Task 6:保存时校验看板引用的属性全部对当前用户可引用(View 不受限)。
     * 看板的统计计算最终走 /object-query/aggregate(那里有同源 fail-fast 校验与行过滤),
     * 这里在保存点提前拒绝,受限用户无法创建引用受限属性的看板卡片。
     * updatedAt/createdAt 为系统列,天然可引用。unrestricted 直通零开销(内存集合判定)。
     */
    private void validateCardPropertyAccessibility(UUID projectId, UUID userId, SaveQuiverDashboardRequest request) {
        DataAccessProfile profile = dataAccessEvaluator.profile(projectId, userId);
        if (profile.unrestricted()) {
            return;
        }
        Map<String, OntologyProperty> properties = ontologyMapper.findProperties(projectId, request.objectTypeId())
                .stream().collect(Collectors.toMap(OntologyProperty::getCode, p -> p, (a, b) -> a));
        if (request.params() != null && request.params().isObject()) {
            requireViewable(request.params().get("timeWindow"), "property", properties, profile);
            requireViewable(request.params().get("threshold"), "property", properties, profile);
            for (JsonNode filter : iterable(request.params().get("filters"))) {
                requireViewable(filter, "property", properties, profile);
            }
        }
        for (JsonNode card : iterable(request.cards())) {
            String type = upper(text(card, "type"));
            switch (type) {
                case "KPI" -> {
                    for (JsonNode metric : iterable(card.get("metrics"))) {
                        requireViewable(metric, "property", properties, profile);
                    }
                }
                case "TREND" -> {
                    requireViewable(card, "dateProperty", properties, profile);
                    requireViewable(card.get("metric"), "property", properties, profile);
                }
                case "BREAKDOWN" -> {
                    requireViewable(card, "dimension", properties, profile);
                    requireViewable(card.get("metric"), "property", properties, profile);
                }
                default -> { /* SOURCE_MATRIX 为纯展示卡片,不引用属性 */ }
            }
        }
    }

    /** 读取 JSON 节点字段并按声明属性校验可引用;系统时间戳(映射不到声明属性)直通。 */
    private void requireViewable(JsonNode node, String field,
                                 Map<String, OntologyProperty> properties, DataAccessProfile profile) {
        String code = text(node, field);
        if (code == null) {
            return;
        }
        OntologyProperty declared = properties.get(code);
        if (declared == null || declared.getId() == null) {
            return;
        }
        if (!profile.propertyViewable(declared.getId())) {
            throw new AppException("PROPERTY_NOT_ACCESSIBLE", "Property is not accessible: " + code);
        }
    }

    private QuiverDashboard visible(UUID projectId, UUID id) {
        return analysisMapper.findQuiverDashboard(projectId, id)
                .orElseThrow(() -> new AppException("QUIVER_DASHBOARD_NOT_FOUND", "Dashboard not found"));
    }

    private QuiverDashboardSummary summary(QuiverDashboard dashboard) {
        return new QuiverDashboardSummary(
                dashboard.getId(), dashboard.getProjectId(), dashboard.getName(), dashboard.getDescription(),
                dashboard.getObjectTypeId(), readTree(dashboard.getParamsJson()), readTree(dashboard.getCardsJson()),
                dashboard.getOwnerId(), dashboard.getVisibility(), dashboard.getVersion(),
                dashboard.getCreatedAt(), dashboard.getUpdatedAt()
        );
    }

    private List<JsonNode> iterable(JsonNode array) {
        if (array == null || !array.isArray()) {
            return List.of();
        }
        List<JsonNode> nodes = new ArrayList<>();
        array.forEach(nodes::add);
        return nodes;
    }

    private String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        return value == null || value.isNull() ? null : value.asText();
    }

    private String dataType(OntologyProperty property) {
        return property.getDataType() == null ? "string" : property.getDataType().toLowerCase(Locale.ROOT);
    }

    private UUID requireAccess(UUID projectId) {
        authorization.requireAnyPermission(projectId, ProjectPermission.ANALYTICS_READ, ProjectPermission.OBJECT_EXPLORE);
        return CurrentUserContext.requireUserId();
    }

    private String write(JsonNode node) {
        try { return objectMapper.writeValueAsString(node); }
        catch (Exception exception) { throw new IllegalStateException("Dashboard payload cannot be serialized", exception); }
    }

    private JsonNode readTree(String value) {
        try { return objectMapper.readTree(value == null ? "{}" : value); }
        catch (Exception exception) { throw new IllegalStateException("Stored dashboard payload is invalid", exception); }
    }

    private String upper(String value) {
        return value == null ? "" : value.trim().toUpperCase(Locale.ROOT);
    }
}
