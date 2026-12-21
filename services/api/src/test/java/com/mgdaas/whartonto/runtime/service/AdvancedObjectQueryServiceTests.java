package com.mgdaas.whartonto.runtime.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.mgdaas.whartonto.authz.model.DataAccessProfile;
import com.mgdaas.whartonto.authz.service.DataAccessEvaluator;
import com.mgdaas.whartonto.authz.service.PropertyOutputSanitizer;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.security.CurrentUser;
import com.mgdaas.whartonto.identity.security.CurrentUserContext;
import com.mgdaas.whartonto.project.security.ProjectAuthorizationService;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.api.ObjectRecordSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.query.ObjectQueryValidator;
import com.mgdaas.whartonto.runtime.query.PostgresObjectQueryExecutor;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import com.mgdaas.whartonto.runtime.search.ObjectSearchGateway;
import com.mgdaas.whartonto.runtime.search.ObjectSearchProperties;
import com.mgdaas.whartonto.runtime.search.SearchCandidates;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class AdvancedObjectQueryServiceTests {
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000002");

    @Test
    void removesOpenSearchCandidatesThatNoLongerMatchPostgresState() {
        UUID projectId = UUID.randomUUID();
        UUID objectTypeId = UUID.randomUUID();
        UUID objectId = UUID.randomUUID();
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        ObjectSearchGateway gateway = mock(ObjectSearchGateway.class);
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setEnabled(true);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        PostgresObjectQueryExecutor fallback = new PostgresObjectQueryExecutor(runtimeMapper, objectMapper);
        DataAccessEvaluator dataAccessEvaluator = mock(DataAccessEvaluator.class);
        AdvancedObjectQueryService service = new AdvancedObjectQueryService(
                mock(ProjectAuthorizationService.class), mock(ObjectQueryValidator.class), fallback, gateway,
                properties, runtimeMapper, dataAccessEvaluator, new PropertyOutputSanitizer(), objectMapper
        );
        ValidatedObjectQuery query = new ValidatedObjectQuery(
                projectId, objectTypeId, null,
                new QueryExpression("PREDICATE", "EQ", "name", TextNode.valueOf("Alpha"), List.of()),
                List.of(), 0, 20, Map.of()
        );
        when(gateway.search(query)).thenReturn(new SearchCandidates(List.of(objectId), 1));
        when(runtimeMapper.findObjectsByIds(projectId, List.of(objectId)))
                .thenReturn(List.of(record(projectId, objectTypeId, objectId, "C-1", "{\"name\":\"Beta\"}")));
        // mismatch 整体回退 PG：候选装载（谓词注入后）不再有匹配行
        when(runtimeMapper.findObjectCandidates(eq(projectId), eq(objectTypeId), eq(10_001),
                org.mockito.ArgumentMatchers.<RowVisibilityFilter.Fragment>any()))
                .thenReturn(List.of());

        // execute 出口要读数据访问画像：隔离用户上下文 + unrestricted 直通
        CurrentUserContext.set(new CurrentUser(
                UUID.fromString("00000000-0000-0000-0000-000000000002"), "analyst", "Analyst", "a@t.cn", 0));
        when(dataAccessEvaluator.profile(org.mockito.ArgumentMatchers.eq(projectId), org.mockito.ArgumentMatchers.any()))
                .thenReturn(DataAccessProfile.unrestrictedProfile());
        try {
            assertThat(service.execute(query).items()).isEmpty();
            // unrestricted 直通：不触发标记批量装载
            verify(runtimeMapper, never()).findObjectMarkings(org.mockito.ArgumentMatchers.any(), anyList());
            // unrestricted + gateway 开启 ⇒ 仍走 OpenSearch 子路径
            verify(gateway).search(query);
        } finally {
            CurrentUserContext.clear();
        }
    }

    /**
     * WHONTO-38 Task 5：searchGateway 关闭 ⇒ PG fallback 子路径。
     * 零 clearance 用户 + 带标记行 ⇒ findObjectCandidates 注入行可见性谓词后
     * 带标记行"物理不存在"，total 同步修正；属性遮蔽仍在该子路径出口生效。
     */
    @Test
    void fallbackSearchInjectsRowVisibilityPredicateForZeroClearanceUser() {
        UUID projectId = UUID.randomUUID();
        UUID objectTypeId = UUID.randomUUID();
        UUID markingId = UUID.randomUUID();
        UUID markedId = UUID.randomUUID();
        UUID plainId = UUID.randomUUID();
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setEnabled(false);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        PostgresObjectQueryExecutor fallback = new PostgresObjectQueryExecutor(runtimeMapper, objectMapper);
        DataAccessEvaluator dataAccessEvaluator = mock(DataAccessEvaluator.class);
        AdvancedObjectQueryService service = new AdvancedObjectQueryService(
                mock(ProjectAuthorizationService.class), mock(ObjectQueryValidator.class), fallback,
                mock(ObjectSearchGateway.class), properties, runtimeMapper, dataAccessEvaluator,
                new PropertyOutputSanitizer(), objectMapper
        );
        ValidatedObjectQuery query = new ValidatedObjectQuery(
                projectId, objectTypeId, null,
                new QueryExpression("PREDICATE", "EQ", "name", TextNode.valueOf("Alpha"), List.of()),
                List.of(), 0, 20, Map.of()
        );
        ObjectRecord marked = record(projectId, objectTypeId, markedId, "P-1",
                "{\"name\":\"Alpha\",\"bank_account\":\"111\"}");
        ObjectRecord plain = record(projectId, objectTypeId, plainId, "P-2",
                "{\"name\":\"Alpha\",\"bank_account\":\"222\"}");
        // 无谓词（旧路径/unrestricted）返回两行；谓词注入（零 clearance）后仅剩无标记行
        when(runtimeMapper.findObjectCandidates(projectId, objectTypeId, 10_001))
                .thenReturn(List.of(marked, plain));
        when(runtimeMapper.findObjectCandidates(eq(projectId), eq(objectTypeId), eq(10_001),
                org.mockito.ArgumentMatchers.<RowVisibilityFilter.Fragment>any()))
                .thenAnswer(invocation -> invocation.getArgument(3) == null
                        ? List.of(marked, plain)
                        : List.of(plain));

        CurrentUserContext.set(new CurrentUser(USER_ID, "analyst", "Analyst", "a@t.cn", 0));
        when(dataAccessEvaluator.profile(eq(projectId), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DataAccessProfile(
                        false, Set.of(), Set.of(markingId), Set.of(), Set.of(), Set.of("bank_account"),
                        Set.of(), Set.of()));
        try {
            ObjectPage page = service.execute(query);

            assertThat(page.items()).extracting(ObjectRecordSummary::primaryKey).containsExactly("P-2");
            assertThat(page.totalElements()).isEqualTo(1);
            // 属性遮蔽与行过滤在同一出口叠加
            assertThat(page.items().get(0).properties().path("bank_account").asText()).isEqualTo("***");
        } finally {
            CurrentUserContext.clear();
        }
    }

    /**
     * WHONTO-38 Task 5 评审修正：rowFilterNeeded（filter != null）时禁用 OpenSearch 子路径。
     * OpenSearch 的 candidates.total() 含其他页上的不可见行，受限用户在"全可见页"会看到
     * 未过滤 total，且 total 会随降级是否触发而翻转——违反"不可见行物理不存在（不计入
     * total）"语义。受限用户直接走 PG fallback（文本+where+可见性一起计数，spec §5.5
     * 接受受限用户的 PG-fallback 延迟）。
     */
    @Test
    void restrictedUserSkipsSearchGatewayAndUsesFilteredFallback() {
        UUID projectId = UUID.randomUUID();
        UUID objectTypeId = UUID.randomUUID();
        UUID markingId = UUID.randomUUID();
        UUID markedId = UUID.randomUUID();
        UUID plainId = UUID.randomUUID();
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        ObjectSearchGateway gateway = mock(ObjectSearchGateway.class);
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setEnabled(true);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        PostgresObjectQueryExecutor fallback = new PostgresObjectQueryExecutor(runtimeMapper, objectMapper);
        DataAccessEvaluator dataAccessEvaluator = mock(DataAccessEvaluator.class);
        AdvancedObjectQueryService service = new AdvancedObjectQueryService(
                mock(ProjectAuthorizationService.class), mock(ObjectQueryValidator.class), fallback, gateway,
                properties, runtimeMapper, dataAccessEvaluator, new PropertyOutputSanitizer(), objectMapper
        );
        ValidatedObjectQuery query = new ValidatedObjectQuery(
                projectId, objectTypeId, null,
                new QueryExpression("PREDICATE", "EQ", "name", TextNode.valueOf("Alpha"), List.of()),
                List.of(), 0, 20, Map.of()
        );
        ObjectRecord marked = record(projectId, objectTypeId, markedId, "P-1",
                "{\"name\":\"Alpha\",\"bank_account\":\"111\"}");
        ObjectRecord plain = record(projectId, objectTypeId, plainId, "P-2",
                "{\"name\":\"Alpha\",\"bank_account\":\"222\"}");
        // 谓词注入（零 clearance）后仅剩无标记行：filtered total = 1
        when(runtimeMapper.findObjectCandidates(eq(projectId), eq(objectTypeId), eq(10_001),
                org.mockito.ArgumentMatchers.<RowVisibilityFilter.Fragment>any()))
                .thenAnswer(invocation -> invocation.getArgument(3) == null
                        ? List.of(marked, plain)
                        : List.of(plain));

        CurrentUserContext.set(new CurrentUser(USER_ID, "analyst", "Analyst", "a@t.cn", 0));
        // 零 clearance + 存在标记 ⇒ rowFilterNeeded，filter != null
        when(dataAccessEvaluator.profile(eq(projectId), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DataAccessProfile(
                        false, Set.of(), Set.of(markingId), Set.of(), Set.of(), Set.of(),
                        Set.of(), Set.of()));
        try {
            ObjectPage page = service.execute(query);

            // 受限用户：PG fallback 结果 + 过滤后 total；完全不触碰 OpenSearch 网关
            assertThat(page.items()).extracting(ObjectRecordSummary::primaryKey).containsExactly("P-2");
            assertThat(page.totalElements()).isEqualTo(1);
            verify(gateway, never()).search(org.mockito.ArgumentMatchers.any());
            // 也不再做 OpenSearch 候选装载（受限路径与候选装载互斥）
            verify(runtimeMapper, never()).findObjectsByIds(org.mockito.ArgumentMatchers.any(), anyList());
        } finally {
            CurrentUserContext.clear();
        }
    }

    /** WHONTO-38 Task 5：OBJECT_TYPE_DENY 的类型在高级搜索里"物理不存在"，与 ObjectQueryService 同错同文。 */
    @Test
    void deniedObjectTypeIsHiddenFromAdvancedSearch() {
        UUID projectId = UUID.randomUUID();
        UUID objectTypeId = UUID.randomUUID();
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setEnabled(false);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        DataAccessEvaluator dataAccessEvaluator = mock(DataAccessEvaluator.class);
        AdvancedObjectQueryService service = new AdvancedObjectQueryService(
                mock(ProjectAuthorizationService.class), mock(ObjectQueryValidator.class),
                new PostgresObjectQueryExecutor(runtimeMapper, objectMapper),
                mock(ObjectSearchGateway.class), properties, runtimeMapper, dataAccessEvaluator,
                new PropertyOutputSanitizer(), objectMapper
        );
        ValidatedObjectQuery query = new ValidatedObjectQuery(
                projectId, objectTypeId, null, null, List.of(), 0, 20, Map.of()
        );

        CurrentUserContext.set(new CurrentUser(USER_ID, "analyst", "Analyst", "a@t.cn", 0));
        when(dataAccessEvaluator.profile(eq(projectId), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DataAccessProfile(
                        false, Set.of(), Set.of(), Set.of(objectTypeId), Set.of(), Set.of(),
                        Set.of(), Set.of()));
        try {
            assertThatThrownBy(() -> service.execute(query))
                    .isInstanceOf(AppException.class)
                    .extracting("errorCode")
                    .isEqualTo("ONTOLOGY_OBJECT_TYPE_NOT_FOUND");
        } finally {
            CurrentUserContext.clear();
        }
    }

    /** Task 4 契约保持：OpenSearch 子路径成功时属性遮蔽照常生效（行全可见 + deny code）。 */
    @Test
    void openSearchPathStillMasksDeniedProperties() {
        UUID projectId = UUID.randomUUID();
        UUID objectTypeId = UUID.randomUUID();
        UUID markingId = UUID.randomUUID();
        UUID plainId = UUID.randomUUID();
        RuntimeMapper runtimeMapper = mock(RuntimeMapper.class);
        ObjectSearchGateway gateway = mock(ObjectSearchGateway.class);
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setEnabled(true);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        PostgresObjectQueryExecutor fallback = new PostgresObjectQueryExecutor(runtimeMapper, objectMapper);
        DataAccessEvaluator dataAccessEvaluator = mock(DataAccessEvaluator.class);
        AdvancedObjectQueryService service = new AdvancedObjectQueryService(
                mock(ProjectAuthorizationService.class), mock(ObjectQueryValidator.class), fallback, gateway,
                properties, runtimeMapper, dataAccessEvaluator, new PropertyOutputSanitizer(), objectMapper
        );
        ValidatedObjectQuery query = new ValidatedObjectQuery(
                projectId, objectTypeId, null,
                new QueryExpression("PREDICATE", "EQ", "name", TextNode.valueOf("Alpha"), List.of()),
                List.of(), 0, 20, Map.of()
        );
        when(gateway.search(query)).thenReturn(new SearchCandidates(List.of(plainId), 1));
        when(runtimeMapper.findObjectsByIds(projectId, List.of(plainId)))
                .thenReturn(List.of(record(projectId, objectTypeId, plainId, "P-2",
                        "{\"name\":\"Alpha\",\"bank_account\":\"222\"}")));

        CurrentUserContext.set(new CurrentUser(USER_ID, "analyst", "Analyst", "a@t.cn", 0));
        // 全集 clearance ⇒ 行过滤直通，仅属性遮蔽生效
        when(dataAccessEvaluator.profile(eq(projectId), org.mockito.ArgumentMatchers.any()))
                .thenReturn(new DataAccessProfile(
                        false, Set.of(markingId), Set.of(markingId), Set.of(), Set.of(),
                        Set.of("bank_account"), Set.of(), Set.of()));
        try {
            ObjectPage page = service.execute(query);

            assertThat(page.items()).extracting(ObjectRecordSummary::primaryKey).containsExactly("P-2");
            assertThat(page.items().get(0).properties().path("bank_account").asText()).isEqualTo("***");
            verify(runtimeMapper, never()).findObjectMarkings(org.mockito.ArgumentMatchers.any(), anyList());
            // 全集 clearance（行过滤直通）+ gateway 开启 ⇒ OpenSearch 子路径照常使用
            verify(gateway).search(query);
        } finally {
            CurrentUserContext.clear();
        }
    }

    private ObjectRecord record(UUID projectId, UUID objectTypeId, UUID objectId, String properties) {
        return record(projectId, objectTypeId, objectId, "C-1", properties);
    }

    private ObjectRecord record(UUID projectId, UUID objectTypeId, UUID objectId, String primaryKey, String properties) {
        ObjectRecord record = new ObjectRecord();
        record.setId(objectId);
        record.setProjectId(projectId);
        record.setObjectTypeId(objectTypeId);
        record.setOntologyVersionId(UUID.randomUUID());
        record.setPrimaryKey(primaryKey);
        record.setEffectiveProperties(properties);
        record.setObjectVersion(1);
        record.setSourceVersion(UUID.randomUUID());
        record.setCreatedAt(LocalDateTime.now());
        record.setUpdatedAt(LocalDateTime.now());
        return record;
    }
}
