package com.mgdaas.whartonto.runtime.query;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.IntNode;
import com.fasterxml.jackson.databind.node.TextNode;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import org.junit.jupiter.api.Test;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PostgresObjectQueryExecutorTests {
    private final RuntimeMapper mapper = mock(RuntimeMapper.class);
    private final PostgresObjectQueryExecutor executor = new PostgresObjectQueryExecutor(mapper, new ObjectMapper());
    private final UUID projectId = UUID.randomUUID();
    private final UUID objectTypeId = UUID.randomUUID();

    @Test
    void filtersSortsAndPagesDeterministically() {
        when(mapper.findObjectCandidates(projectId, objectTypeId, 10_001, null)).thenReturn(List.of(
                record("C-3", "{\"name\":\"Beta\",\"amount\":7}"),
                record("C-2", "{\"name\":\"Alpha Two\",\"amount\":20}"),
                record("C-1", "{\"name\":\"Alpha One\",\"amount\":10}")
        ));
        QueryExpression where = new QueryExpression("PREDICATE", "GTE", "amount", IntNode.valueOf(10), List.of());
        ValidatedObjectQuery query = new ValidatedObjectQuery(
                projectId, objectTypeId, "alpha", where, List.of(new QuerySort("amount", "DESC")),
                0, 1, Map.of()
        );

        ObjectPage page = executor.search(query);

        assertThat(page.totalElements()).isEqualTo(2);
        assertThat(page.items()).extracting("primaryKey").containsExactly("C-2");
    }

    @Test
    void readsSystemTimestampsFromRecordColumnsInsteadOfThePropertiesJson() {
        // A 的 properties JSON 里有一个同名 updatedAt 诱饵:桶成员按列算,谓词必须用同一来源
        when(mapper.findObjectCandidates(projectId, objectTypeId, 10_001, null)).thenReturn(List.of(
                record("A", "{\"updatedAt\":\"2019-01-01T00:00\"}", LocalDateTime.of(2026, 9, 1, 10, 0)),
                record("B", "{}", LocalDateTime.of(2026, 9, 10, 10, 0)),
                record("C", "{}", LocalDateTime.of(2026, 9, 20, 10, 0))
        ));
        QueryExpression where = new QueryExpression("GROUP", "AND", null, null, List.of(
                new QueryExpression("PREDICATE", "GTE", "updatedAt", TextNode.valueOf("2026-09-01"), List.of()),
                new QueryExpression("PREDICATE", "LT", "updatedAt", TextNode.valueOf("2026-09-02"), List.of())
        ));

        ObjectPage page = executor.search(new ValidatedObjectQuery(
                projectId, objectTypeId, null, where, List.of(), 0, 50, Map.of()
        ));

        assertThat(page.totalElements()).isEqualTo(1);
        assertThat(page.items()).extracting("primaryKey").containsExactly("A");
    }

    @Test
    void matchesCreatedAtPredicatesFromTheRecordColumn() {
        ObjectRecord created = record("A", "{}", LocalDateTime.of(2026, 9, 20, 10, 0));
        created.setCreatedAt(LocalDateTime.of(2026, 9, 1, 8, 30));
        ObjectRecord older = record("B", "{}", LocalDateTime.of(2026, 9, 20, 10, 0));
        older.setCreatedAt(LocalDateTime.of(2026, 5, 1, 8, 30));
        when(mapper.findObjectCandidates(projectId, objectTypeId, 10_001, null)).thenReturn(List.of(created, older));
        QueryExpression where = new QueryExpression("PREDICATE", "GTE", "createdAt",
                TextNode.valueOf("2026-09-01T00:00:00"), List.of());

        ObjectPage page = executor.search(new ValidatedObjectQuery(
                projectId, objectTypeId, null, where, List.of(), 0, 50, Map.of()
        ));

        assertThat(page.items()).extracting("primaryKey").containsExactly("A");
    }

    /**
     * createdAt 与 updatedAt 一样只存在于 object_record 的列上,对象类型不会声明它。
     * 排序必须和谓词路径同源读列:退化成 {@code properties().get("createdAt")}(null)会让所有行比较相等,
     * 结果悄然变成“按记录 id 排序”。
     *
     * <p>三条记录的 updatedAt 相同(并列),id 递增,因此旧实现会稳定地按 id 升序返回 newest→oldest,
     * 与期望的最早优先顺序明显不同,测试不会靠随机 id 侥幸通过。
     */
    @Test
    void sortsCreatedAtFromTheRecordColumnLikeUpdatedAt() {
        LocalDateTime tiedUpdatedAt = LocalDateTime.of(2026, 1, 1, 0, 0);
        ObjectRecord newest = record("newest", "{}", tiedUpdatedAt);
        newest.setId(UUID.fromString("00000000-0000-0000-0000-000000000001"));
        newest.setCreatedAt(LocalDateTime.of(2026, 9, 20, 10, 0));
        ObjectRecord oldest = record("oldest", "{}", tiedUpdatedAt);
        oldest.setId(UUID.fromString("00000000-0000-0000-0000-000000000002"));
        oldest.setCreatedAt(LocalDateTime.of(2026, 9, 1, 10, 0));
        ObjectRecord middle = record("middle", "{}", tiedUpdatedAt);
        middle.setId(UUID.fromString("00000000-0000-0000-0000-000000000003"));
        middle.setCreatedAt(LocalDateTime.of(2026, 9, 10, 10, 0));
        when(mapper.findObjectCandidates(projectId, objectTypeId, 10_001, null))
                .thenReturn(List.of(newest, oldest, middle));

        ObjectPage page = executor.search(new ValidatedObjectQuery(
                projectId, objectTypeId, null, null,
                List.of(new QuerySort("createdAt", "ASC")), 0, 50, Map.of()
        ));

        assertThat(page.items()).extracting("primaryKey").containsExactly("oldest", "middle", "newest");
    }

    /** updatedAt 的列读取不能被 createdAt 的修复改动。 */
    @Test
    void keepsSortingUpdatedAtFromTheRecordColumn() {
        ObjectRecord recent = record("recent", "{}", LocalDateTime.of(2026, 9, 20, 10, 0));
        recent.setCreatedAt(LocalDateTime.of(2026, 1, 1, 10, 0));
        ObjectRecord stale = record("stale", "{}", LocalDateTime.of(2026, 9, 1, 10, 0));
        stale.setCreatedAt(LocalDateTime.of(2026, 9, 25, 10, 0));
        when(mapper.findObjectCandidates(projectId, objectTypeId, 10_001, null)).thenReturn(List.of(recent, stale));

        ObjectPage page = executor.search(new ValidatedObjectQuery(
                projectId, objectTypeId, null, null,
                List.of(new QuerySort("updatedAt", "DESC")), 0, 50, Map.of()
        ));

        assertThat(page.items()).extracting("primaryKey").containsExactly("recent", "stale");
    }

    @Test
    void rejectsUnboundedFallback() {        List<ObjectRecord> records = new ArrayList<>();
        for (int i = 0; i < 10_001; i++) {
            records.add(record("C-" + i, "{}"));
        }
        when(mapper.findObjectCandidates(projectId, objectTypeId, 10_001, null)).thenReturn(records);

        assertThatThrownBy(() -> executor.search(new ValidatedObjectQuery(
                projectId, objectTypeId, null, null, List.of(), 0, 20, Map.of()
        ))).isInstanceOf(AppException.class).extracting("errorCode").isEqualTo("OBJECT_QUERY_TOO_BROAD");
    }

    private ObjectRecord record(String primaryKey, String properties) {
        return record(primaryKey, properties, LocalDateTime.now());
    }

    private ObjectRecord record(String primaryKey, String properties, LocalDateTime timestamp) {
        ObjectRecord record = new ObjectRecord();
        record.setId(UUID.randomUUID());
        record.setProjectId(projectId);
        record.setObjectTypeId(objectTypeId);
        record.setOntologyVersionId(UUID.randomUUID());
        record.setPrimaryKey(primaryKey);
        record.setEffectiveProperties(properties);
        record.setObjectVersion(1);
        record.setSourceVersion(UUID.randomUUID());
        record.setCreatedAt(timestamp);
        record.setUpdatedAt(timestamp);
        return record;
    }
}
