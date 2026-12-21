package com.mgdaas.whartonto.runtime.query;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.authz.service.RowVisibilityFilter;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.runtime.api.ObjectPage;
import com.mgdaas.whartonto.runtime.api.ObjectRecordSummary;
import com.mgdaas.whartonto.runtime.mapper.RuntimeMapper;
import com.mgdaas.whartonto.runtime.model.ObjectRecord;
import com.mgdaas.whartonto.runtime.service.ObjectQueryService;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;

@Component
public class PostgresObjectQueryExecutor {
    public static final int MAX_CANDIDATES = 10_000;
    private final RuntimeMapper runtimeMapper;
    private final ObjectMapper objectMapper;

    public PostgresObjectQueryExecutor(RuntimeMapper runtimeMapper, ObjectMapper objectMapper) {
        this.runtimeMapper = runtimeMapper;
        this.objectMapper = objectMapper;
    }

    /**
     * WHONTO-38 Task 5：search 增行可见性谓词入口。filter 为空（admin/零配置/全集 clearance）
     * 直通旧无谓词查询，保持零开销；非空时 findObjectCandidates 在 SQL 侧预滤不可见行。
     */
    public ObjectPage search(ValidatedObjectQuery query) {
        return search(query, null);
    }

    public ObjectPage search(ValidatedObjectQuery query, RowVisibilityFilter.Fragment filter) {
        List<ObjectRecord> candidates = runtimeMapper.findObjectCandidates(
                query.projectId(), query.objectTypeId(), MAX_CANDIDATES + 1, filter
        );
        if (candidates.size() > MAX_CANDIDATES) {
            throw new AppException("OBJECT_QUERY_TOO_BROAD", "Query exceeds the PostgreSQL fallback candidate limit");
        }
        List<EvaluatedRecord> matched = new ArrayList<>();
        for (ObjectRecord record : candidates) {
            JsonNode properties = parse(record.getEffectiveProperties());
            if (matchesText(query.text(), record, properties)
                    && PredicateMatcher.matches(query.where(), properties, record)) {
                matched.add(new EvaluatedRecord(record, properties));
            }
        }
        matched.sort(comparator(query.sort()));
        long total = matched.size();
        int from = (int) Math.min(total, query.offset());
        int to = Math.min(matched.size(), from + query.size());
        List<ObjectRecordSummary> items = matched.subList(from, to).stream().map(this::summary).toList();
        int pages = total == 0 ? 0 : (int) (((total - 1) / query.size()) + 1);
        return new ObjectPage(items, query.page(), query.size(), total, pages);
    }

    public boolean matchesRecord(ValidatedObjectQuery query, ObjectRecord record) {
        JsonNode properties = parse(record.getEffectiveProperties());
        return matchesText(query.text(), record, properties)
                && PredicateMatcher.matches(query.where(), properties, record);
    }

    private boolean matchesText(String text, ObjectRecord record, JsonNode properties) {
        if (text == null) {
            return true;
        }
        String needle = text.toLowerCase(Locale.ROOT);
        return record.getPrimaryKey().toLowerCase(Locale.ROOT).contains(needle)
                || properties.toString().toLowerCase(Locale.ROOT).contains(needle);
    }

    private Comparator<EvaluatedRecord> comparator(List<QuerySort> sorts) {
        Comparator<EvaluatedRecord> comparator = (left, right) -> 0;
        for (QuerySort sort : sorts) {
            Comparator<EvaluatedRecord> next = (left, right) -> PredicateMatcher.compare(
                    sortValue(left, sort.field()), sortValue(right, sort.field()));
            if ("DESC".equals(sort.direction())) {
                next = next.reversed();
            }
            comparator = comparator.thenComparing(next);
        }
        return comparator.thenComparing(value -> value.record().getId());
    }

    /**
     * 排序取值:系统时间戳从记录列读,与 {@link PredicateMatcher#predicateValue} 同源同格式,
     * 否则读 properties JSON。{@code createdAt} 必须和 {@code updatedAt} 一样走列 ——
     * 声明属性里没有它,落回 {@code properties().get("createdAt")}(null)会让所有行比较相等,
     * 排序悄然退化成按记录 id 排序。
     */
    private JsonNode sortValue(EvaluatedRecord value, String field) {
        if ("primaryKey".equals(field)) {
            return objectMapper.getNodeFactory().textNode(value.record().getPrimaryKey());
        }
        if (SystemTimestamps.UPDATED_AT.equals(field) || SystemTimestamps.CREATED_AT.equals(field)) {
            return SystemTimestamps.key(field, value.record())
                    .<JsonNode>map(text -> objectMapper.getNodeFactory().textNode(text))
                    .orElseGet(() -> objectMapper.getNodeFactory().nullNode());
        }
        return value.properties().get(field);
    }

    private ObjectRecordSummary summary(EvaluatedRecord value) {
        ObjectRecord record = value.record();
        return new ObjectRecordSummary(
                record.getId(), record.getObjectTypeId(), record.getPrimaryKey(),
                ObjectQueryService.encodeObjectKey(record.getPrimaryKey()), value.properties(),
                record.getObjectVersion(), record.getOntologyVersionId(), record.getSourceVersion(),
                record.getCreatedAt(), record.getUpdatedAt()
        );
    }

    private JsonNode parse(String json) {
        try {
            return objectMapper.readTree(json == null ? "{}" : json);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Stored object properties are invalid", exception);
        }
    }

    private record EvaluatedRecord(ObjectRecord record, JsonNode properties) {
    }
}
