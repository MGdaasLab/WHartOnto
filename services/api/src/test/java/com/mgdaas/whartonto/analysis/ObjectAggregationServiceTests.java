package com.mgdaas.whartonto.analysis;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.analysis.query.AggregationGroupBy;
import com.mgdaas.whartonto.analysis.query.AggregationMetric;
import com.mgdaas.whartonto.analysis.query.AggregationRequest;
import com.mgdaas.whartonto.analysis.query.AggregationResult;
import com.mgdaas.whartonto.analysis.query.AggregationTimeWindow;
import com.mgdaas.whartonto.analysis.query.AggregationValidator;
import com.mgdaas.whartonto.analysis.query.ObjectAggregateGateway;
import com.mgdaas.whartonto.analysis.service.ObjectAggregationService;
import com.mgdaas.whartonto.analysis.service.PostgresObjectAggregateGateway;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.ontology.mapper.OntologyMapper;
import com.mgdaas.whartonto.ontology.model.OntologyObjectType;
import com.mgdaas.whartonto.ontology.model.OntologyProperty;
import com.mgdaas.whartonto.project.model.ProjectPermission;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.query.ObjectQueryRequest;
import com.mgdaas.whartonto.runtime.query.ObjectQueryValidator;
import com.mgdaas.whartonto.runtime.query.PostgresObjectQueryExecutor;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ObjectAggregationServiceTests {
    private final UUID projectId = UUID.randomUUID();
    private final UUID objectTypeId = UUID.randomUUID();
    private final ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
    private final UUID viewerId = UUID.randomUUID();

    @AfterEach
    void clearCurrentUser() {
        CurrentUserContext.clear();
    }

    @org.junit.jupiter.api.BeforeEach
    void setCurrentUser() {
        CurrentUserContext.set(new CurrentUser(viewerId, "analyst", "Analyst", "a@t.cn", 0));
    }

    private ObjectAggregationService service(RuntimeMapper runtimeMapper, OntologyMapper ontologyMapper) {
        return service(runtimeMapper, ontologyMapper, Clock.systemDefaultZone());
    }

    private ObjectAggregationService service(RuntimeMapper runtimeMapper, OntologyMapper ontologyMapper, Clock clock) {
        ProjectAuthorizationService authorization = mock(ProjectAuthorizationService.class);
        ObjectQueryValidator validator = new ObjectQueryValidator(ontologyMapper);
        AggregationValidator aggregationValidator = new AggregationValidator(ontologyMapper);
        PostgresObjectQueryExecutor executor = new PostgresObjectQueryExecutor(runtimeMapper, objectMapper);
        ObjectAggregateGateway gateway = new PostgresObjectAggregateGateway(
                executor, runtimeMapper, objectMapper, clock);
        // WHONTO-38 Task 6:单测默认 unrestricted 直通(数据级授权语义由 ObjectAggregationAuthzTests 覆盖)
        DataAccessEvaluator dataAccessEvaluator = mock(DataAccessEvaluator.class);
        when(dataAccessEvaluator.profile(any(UUID.class), any(UUID.class)))
                .thenReturn(DataAccessProfile.unrestrictedProfile());
        return new ObjectAggregationService(authorization, validator, aggregationValidator, gateway,
                dataAccessEvaluator);
    }

    /** 固定“现在”的时刻,让时间窗口过滤的断言不随真实日期漂移。 */
    private Clock windowClock(String localDateTimeIso, ZoneOffset offset) {
        return Clock.fixed(LocalDateTime.parse(localDateTimeIso).toInstant(offset), offset);
    }

    private AggregationRequest countRequest(AggregationTimeWindow timeWindow) {
        return new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                null, null, timeWindow
        );
    }

    private OntologyMapper ontologyMapperWithProperties(OntologyProperty... properties) {
        OntologyMapper ontologyMapper = mock(OntologyMapper.class);
        OntologyObjectType type = new OntologyObjectType();
        type.setId(objectTypeId);
        type.setProjectId(projectId);
        when(ontologyMapper.findObjectType(projectId, objectTypeId)).thenReturn(Optional.of(type));
        when(ontologyMapper.findProperties(projectId, objectTypeId)).thenReturn(List.of(properties));
        return ontologyMapper;
    }

    private OntologyProperty property(String code, String dataType) {
        OntologyProperty property = new OntologyProperty();
        property.setProjectId(projectId);
        property.setObjectTypeId(objectTypeId);
        property.setCode(code);
        property.setName(code);
        property.setDataType(dataType);
        return property;
    }

    private ObjectRecord record(String primaryKey, String propertiesJson, String updatedAtIso) {
        ObjectRecord record = new ObjectRecord();
        record.setId(UUID.randomUUID());
        record.setProjectId(projectId);
        record.setObjectTypeId(objectTypeId);
        record.setOntologyVersionId(UUID.randomUUID());
        record.setPrimaryKey(primaryKey);
        record.setEffectiveProperties(propertiesJson);
        record.setObjectVersion(1);
        record.setSourceVersion(UUID.randomUUID());
        record.setCreatedAt(LocalDateTime.parse(updatedAtIso));
        record.setUpdatedAt(LocalDateTime.parse(updatedAtIso));
        return record;
    }

    @Test
    void computesKpiMetricsInSingleBucket() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{\"status\":\"ACTIVE\",\"amount\":100,\"risk\":0.2}", "2026-09-01T10:00:00"),
                        record("b", "{\"status\":\"ACTIVE\",\"amount\":\"oops\",\"risk\":0.9}", "2026-09-02T10:00:00"),
                        record("c", "{\"status\":\"CLOSED\",\"amount\":50}", "2026-09-03T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(
                property("status", "string"), property("amount", "number"), property("risk", "number"));

        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(
                        new AggregationMetric("COUNT", null, null, null),
                        new AggregationMetric("SUM", "amount", null, null),
                        new AggregationMetric("AVG", "risk", null, null),
                        new AggregationMetric("CONDITIONAL_COUNT", "risk", "GTE", 0.6)
                ),
                null, null, null
        ));

        assertThat(result.buckets()).hasSize(1);
        Map<String, Object> values = result.buckets().getFirst().values();
        assertThat(((Number) values.get("COUNT")).longValue()).isEqualTo(3L);
        assertThat(((Number) values.get("SUM_amount")).doubleValue()).isEqualTo(150.0);
        assertThat(((Number) values.get("AVG_risk")).doubleValue()).isEqualTo(0.55);
        assertThat(((Number) values.get("CONDITIONAL_COUNT_risk_GTE_0.6")).longValue()).isEqualTo(1L);
        assertThat(result.objectCount()).isEqualTo(3L);
        assertThat(result.truncated()).isFalse();
        assertThat(result.skippedValues()).containsEntry("SUM_amount", 1L).containsEntry("AVG_risk", 1L);
    }
    @Test
    void groupsByStringPropertySortedByCountDescThenKeyAsc() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{\"status\":\"ACTIVE\"}", "2026-09-01T10:00:00"),
                        record("b", "{\"status\":\"CLOSED\"}", "2026-09-02T10:00:00"),
                        record("c", "{\"status\":\"ACTIVE\"}", "2026-09-03T10:00:00"),
                        record("d", "{}", "2026-09-04T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("status", "string"));

        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), null, null
        ));

        assertThat(result.buckets()).extracting(AggregationResult.AggregationBucket::key)
                .containsExactly("ACTIVE", "CLOSED", "(missing)");
        assertThat(((Number) result.buckets().getFirst().values().get("COUNT")).longValue()).isEqualTo(2L);
    }

    @Test
    void bucketsDatePropertyIntoIsoDayKeys() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{\"created\":\"2026-09-01\"}", "2026-09-01T10:00:00"),
                        record("b", "{\"created\":\"2026-09-01T14:30:00\"}", "2026-09-02T10:00:00"),
                        record("c", "{\"created\":\"2026-09-05\"}", "2026-09-05T10:00:00"),
                        record("d", "{\"created\":\"not-a-date\"}", "2026-09-06T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("created", "datetime"));

        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "created", null, "DAY"), null, null
        ));

        assertThat(result.buckets()).extracting(AggregationResult.AggregationBucket::key)
                .containsExactly("2026-09-01", "2026-09-05");
        assertThat(result.skippedValues()).containsEntry("GROUP_BY", 1L);
    }

    @Test
    void bucketsSystemUpdatedAtTimestamp() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{}", "2026-09-01T10:00:00"),
                        record("b", "{}", "2026-09-02T10:00:00"),
                        record("c", "{}", "2026-09-02T11:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();

        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "WEEK"), null, null
        ));

        assertThat(result.buckets()).hasSize(1);
        assertThat(((Number) result.buckets().getFirst().values().get("COUNT")).longValue()).isEqualTo(3L);
    }

    @Test
    void appliesWherePredicateBeforeAggregating() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{\"status\":\"ACTIVE\",\"amount\":100}", "2026-09-01T10:00:00"),
                        record("b", "{\"status\":\"CLOSED\",\"amount\":900}", "2026-09-02T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("status", "string"), property("amount", "number"));

        ObjectQueryRequest where = new ObjectQueryRequest(objectTypeId, null,
                new com.mgdaas.whartonto.runtime.query.QueryExpression("PREDICATE", "EQ", "status",
                        objectMapper.valueToTree("ACTIVE"), List.of()),
                null, null, null);
        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, where,
                List.of(new AggregationMetric("SUM", "amount", null, null)),
                null, null, null
        ));

        assertThat(((Number) result.buckets().getFirst().values().get("SUM_amount")).longValue()).isEqualTo(100L);
        assertThat(result.objectCount()).isEqualTo(1L);
    }

    @Test
    void rejectsInvalidGroupPropertyAndMetricProperty() {
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("status", "string"), property("amount", "number"));

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "nope", null, null), null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_GROUP_PROPERTY_INVALID");

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("SUM", "status", null, null)),
                null, null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_METRIC_PROPERTY_INVALID");

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("SUM", "createdAt", null, null)),
                null, null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_METRIC_PROPERTY_INVALID");
    }

    @Test
    void rejectsDateBucketOnNonDatePropertyAndBadInterval() {
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("status", "string"));

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "status", null, "DAY"), null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_DATE_PROPERTY_INVALID");

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "HOUR"), null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_DATE_PROPERTY_INVALID");
    }

    @Test
    void capsBucketsAndRejectsTooManyBuckets() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        List<ObjectRecord> many = new java.util.ArrayList<>();
        for (int i = 0; i < 80; i++) {
            many.add(record("k" + i, "{\"status\":\"s" + i + "\"}", "2026-09-01T10:00:00"));
        }
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any())).thenReturn(many);
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("status", "string"));

        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 60, null
        ));
        assertThat(result.buckets()).hasSize(60);
        // 桶被 maxBuckets 截断时必须如实上报保留的是计数最高的分组,否则看板无法准确提示“只展示了前 N 组”
        assertThat(result.truncated()).isTrue();
        assertThat(result.truncatedEnd()).isEqualTo(AggregationResult.TruncatedEnd.TOP);

        AggregationResult underLimit = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 200, null
        ));
        assertThat(underLimit.buckets()).hasSize(80);
        assertThat(underLimit.truncated()).isFalse();
        assertThat(underLimit.truncatedEnd()).isNull();

        assertThatThrownBy(() -> service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("PROPERTY", "status", null, null), 201, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_TOO_MANY_BUCKETS");
    }

    /**
     * 90d + DAY 会产出 90 个桶,超过看板的 maxBuckets=60。日期序列按时间升序返回,
     * 因此必须丢弃最旧的一端、保留最近 60 个桶:分析师要的是近期趋势,
     * 而且只有如实上报保留端,看板才能提示“仅展示最近 N 个数据点”。
     */
    @Test
    void keepsTheNewestDateBucketsWhenTheSeriesExceedsTheCap() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        List<ObjectRecord> many = new java.util.ArrayList<>();
        LocalDate start = LocalDate.of(2026, 1, 1);
        for (int i = 0; i < 80; i++) {
            many.add(record("k" + i, "{}", start.plusDays(i) + "T10:00:00"));
        }
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any())).thenReturn(many);
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();

        AggregationResult result = service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                new AggregationGroupBy("DATE_BUCKET", "updatedAt", null, "DAY"), 60, null
        ));

        assertThat(result.buckets()).hasSize(60);
        assertThat(result.buckets().getFirst().key()).isEqualTo("2026-01-21");
        assertThat(result.buckets().getLast().key()).isEqualTo("2026-03-21");
        assertThat(result.truncated()).isTrue();
        assertThat(result.truncatedEnd()).isEqualTo(AggregationResult.TruncatedEnd.LATEST);
    }

    /** 候选集超过上限时是拒绝而不是截断,测试名要与行为一致。 */
    @Test
    void rejectsWhenCandidatesExceedTheCap() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        List<ObjectRecord> many = new java.util.ArrayList<>();
        for (int i = 0; i < PostgresObjectQueryExecutor.MAX_CANDIDATES + 1; i++) {
            many.add(record("k" + i, "{}", "2026-09-01T10:00:00"));
        }
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any())).thenReturn(many);
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();

        assertThatThrownBy(() -> service(runtimeMapper, ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("COUNT", null, null, null)), null, null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("OBJECT_QUERY_TOO_BROAD");
    }

    @Test
    void rejectsEmptyMetricsAndUnknownType() {
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(), null, null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_AGGREGATION_INVALID");

        assertThatThrownBy(() -> service(mock(RuntimeMapper.class), ontologyMapper).aggregate(projectId, new AggregationRequest(
                objectTypeId, null, List.of(new AggregationMetric("MEDIAN", "amount", null, null)), null, null, null)))
                .isInstanceOf(AppException.class)
                .extracting(e -> ((AppException) e).getErrorCode())
                .isEqualTo("ANALYSIS_AGGREGATION_INVALID");
    }

    @Test
    void excludesCandidatesOutsideTheTimeWindow() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{}", "2026-05-18T10:00:00"),
                        record("b", "{}", "2026-05-10T10:00:00"),
                        record("c", "{}", "2026-04-01T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();
        ObjectAggregationService service = service(
                runtimeMapper, ontologyMapper, windowClock("2026-05-20T09:00:00", ZoneOffset.UTC));

        AggregationResult sevenDays = service.aggregate(projectId, countRequest(new AggregationTimeWindow("updatedAt", "DAY", "7d")));
        assertThat(sevenDays.objectCount()).isEqualTo(1L);
        assertThat(((Number) sevenDays.buckets().getFirst().values().get("COUNT")).longValue()).isEqualTo(1L);

        AggregationResult thirtyDays = service.aggregate(projectId, countRequest(new AggregationTimeWindow("updatedAt", "DAY", "30d")));
        assertThat(thirtyDays.objectCount()).isEqualTo(2L);

        AggregationResult ninetyDays = service.aggregate(projectId, countRequest(new AggregationTimeWindow("updatedAt", "DAY", "90d")));
        assertThat(ninetyDays.objectCount()).isEqualTo(3L);
    }

    @Test
    void withoutATimeWindowEveryCandidateIsAggregated() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("a", "{}", "2019-01-01T10:00:00"),
                        record("b", "{}", "2026-05-10T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();

        AggregationResult result = service(runtimeMapper, ontologyMapper)
                .aggregate(projectId, countRequest(null));

        assertThat(result.objectCount()).isEqualTo(2L);
    }

    @Test
    void quarterToDateWindowStartsAtTheQuarterBoundary() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("boundary", "{}", "2026-04-01T00:00:00"),
                        record("previousQuarter", "{}", "2026-03-31T23:59:59"),
                        record("current", "{}", "2026-05-19T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties();
        ObjectAggregationService service = service(
                runtimeMapper, ontologyMapper, windowClock("2026-05-20T09:00:00", ZoneOffset.UTC));

        AggregationResult result = service.aggregate(projectId, countRequest(new AggregationTimeWindow("updatedAt", "MONTH", "qtd")));

        assertThat(result.objectCount()).isEqualTo(2L);
        assertThat(((Number) result.buckets().getFirst().values().get("COUNT")).longValue()).isEqualTo(2L);
    }

    @Test
    void readsTheWindowTimestampFromASystemOrDeclaredDateProperty() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("declaredInWindow", "{\"created\":\"2026-05-15\"}", "2019-01-01T10:00:00"),
                        record("declaredTooOld", "{\"created\":\"2026-01-01\"}", "2026-05-19T10:00:00"),
                        record("noTimestamp", "{}", "2026-05-19T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("created", "datetime"));
        ObjectAggregationService service = service(
                runtimeMapper, ontologyMapper, windowClock("2026-05-20T09:00:00", ZoneOffset.UTC));

        // 声明属性:窗口读 created 而不是系统 updatedAt,缺时间戳的对象无法证明在窗口内,按 SQL ">= NULL" 语义排除
        AggregationResult byDeclared = service.aggregate(projectId, countRequest(new AggregationTimeWindow("created", "DAY", "30d")));
        assertThat(byDeclared.objectCount()).isEqualTo(1L);

        // 系统时间戳:读记录列,行为与 DATE_BUCKET 的 systemTimestampKey 一致
        AggregationResult bySystem = service.aggregate(projectId, countRequest(new AggregationTimeWindow("updatedAt", "DAY", "30d")));
        assertThat(bySystem.objectCount()).isEqualTo(2L);
    }

    @Test
    void appliesTheTimeWindowTogetherWithTheWherePredicate() {
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        when(runtimeMapper.findObjectCandidates(any(UUID.class), any(UUID.class), any(Integer.class), any()))
                .thenReturn(List.of(
                        record("recentActive", "{\"status\":\"ACTIVE\"}", "2026-05-18T10:00:00"),
                        record("recentClosed", "{\"status\":\"CLOSED\"}", "2026-05-18T10:00:00"),
                        record("staleActive", "{\"status\":\"ACTIVE\"}", "2026-01-01T10:00:00")
                ));
        OntologyMapper ontologyMapper = ontologyMapperWithProperties(property("status", "string"));
        ObjectAggregationService service = service(
                runtimeMapper, ontologyMapper, windowClock("2026-05-20T09:00:00", ZoneOffset.UTC));
        ObjectQueryRequest where = new ObjectQueryRequest(objectTypeId, null,
                new com.mgdaas.whartonto.runtime.query.QueryExpression("PREDICATE", "EQ", "status",
                        objectMapper.valueToTree("ACTIVE"), List.of()),
                null, null, null);

        AggregationResult result = service.aggregate(projectId, new AggregationRequest(
                objectTypeId, where,
                List.of(new AggregationMetric("COUNT", null, null, null)),
                null, null, new AggregationTimeWindow("updatedAt", "DAY", "7d")
        ));

        assertThat(result.objectCount()).isEqualTo(1L);
    }
}
