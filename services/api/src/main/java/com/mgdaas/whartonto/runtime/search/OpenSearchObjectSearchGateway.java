package com.mgdaas.whartonto.runtime.search;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.QuerySort;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;

@Component
public class OpenSearchObjectSearchGateway implements ObjectSearchGateway {
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "PUT", "POST");
    private final HttpClient client;
    private final ObjectMapper objectMapper;
    private final ObjectSearchProperties properties;

    public OpenSearchObjectSearchGateway(HttpClient objectSearchHttpClient, ObjectMapper objectMapper,
                                         ObjectSearchProperties properties) {
        this.client = objectSearchHttpClient;
        this.objectMapper = objectMapper;
        this.properties = properties;
        validateName(properties.getIndex());
        validateName(properties.getAlias());
    }

    public void ensureIndex() {
        HttpResponse<String> head = exchange("HEAD", "/" + properties.getAlias(), null, true);
        if (head.statusCode() == 200) {
            return;
        }
        ObjectNode root = objectMapper.createObjectNode();
        ObjectNode mappings = root.putObject("mappings").putObject("properties");
        mappings.putObject("projectId").put("type", "keyword");
        mappings.putObject("objectTypeId").put("type", "keyword");
        mappings.putObject("objectId").put("type", "keyword");
        mappings.putObject("primaryKey").put("type", "keyword");
        mappings.putObject("properties").put("type", "flat_object");
        mappings.putObject("searchText").put("type", "text");
        mappings.putObject("objectVersion").put("type", "long");
        mappings.putObject("updatedAt").put("type", "date");
        root.putObject("aliases").putObject(properties.getAlias()).put("is_write_index", true);
        requireSuccess(exchange("PUT", "/" + properties.getIndex(), write(root), false), "index bootstrap");
    }

    @Override
    public SearchCandidates search(ValidatedObjectQuery query) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("from", query.offset());
        root.put("size", query.size());
        ObjectNode bool = root.putObject("query").putObject("bool");
        ArrayNode filter = bool.putArray("filter");
        filter.add(term("projectId", query.projectId().toString()));
        filter.add(term("objectTypeId", query.objectTypeId().toString()));
        if (query.where() != null) {
            filter.add(expression(query.where()));
        }
        if (query.text() != null) {
            ObjectNode multi = bool.putArray("must").addObject().putObject("multi_match");
            multi.put("query", query.text());
            multi.putArray("fields").add("primaryKey^2").add("searchText");
        }
        ArrayNode sort = root.putArray("sort");
        for (QuerySort querySort : query.sort()) {
            sort.addObject().putObject(sortField(querySort.field())).put("order", querySort.direction().toLowerCase());
        }
        sort.addObject().putObject("objectId").put("order", "asc");
        HttpResponse<String> response = exchange("POST", "/" + properties.getAlias() + "/_search", write(root), false);
        requireSuccess(response, "search");
        try {
            JsonNode hits = objectMapper.readTree(response.body()).path("hits");
            List<UUID> ids = new ArrayList<>();
            for (JsonNode hit : hits.path("hits")) {
                String value = hit.path("_source").path("objectId").asText(hit.path("_id").asText());
                ids.add(UUID.fromString(value));
            }
            JsonNode totalNode = hits.path("total");
            long total = totalNode.isObject() ? totalNode.path("value").asLong() : totalNode.asLong(ids.size());
            return new SearchCandidates(List.copyOf(ids), total);
        } catch (Exception exception) {
            throw new ObjectSearchException("OpenSearch returned an invalid search response", exception);
        }
    }

    @Override
    public void bulk(List<ObjectSearchDocument> documents, List<UUID> deletes) {
        if (documents.isEmpty() && deletes.isEmpty()) {
            return;
        }
        StringBuilder body = new StringBuilder();
        try {
            for (ObjectSearchDocument document : documents) {
                ObjectNode metadata = objectMapper.createObjectNode();
                metadata.putObject("index").put("_index", properties.getAlias()).put("_id", document.objectId().toString());
                body.append(objectMapper.writeValueAsString(metadata)).append('\n');
                body.append(objectMapper.writeValueAsString(document)).append('\n');
            }
            for (UUID id : deletes) {
                ObjectNode metadata = objectMapper.createObjectNode();
                metadata.putObject("delete").put("_index", properties.getAlias()).put("_id", id.toString());
                body.append(objectMapper.writeValueAsString(metadata)).append('\n');
            }
        } catch (IOException exception) {
            throw new ObjectSearchException("OpenSearch bulk request could not be serialized", exception);
        }
        HttpResponse<String> response = exchange("POST", "/_bulk", body.toString(), false);
        requireSuccess(response, "bulk indexing");
        try {
            if (objectMapper.readTree(response.body()).path("errors").asBoolean()) {
                throw new ObjectSearchException("OpenSearch rejected one or more bulk operations");
            }
        } catch (IOException exception) {
            throw new ObjectSearchException("OpenSearch returned an invalid bulk response", exception);
        }
    }

    private ObjectNode expression(QueryExpression expression) {
        if ("GROUP".equals(expression.kind())) {
            ObjectNode root = objectMapper.createObjectNode();
            ObjectNode bool = root.putObject("bool");
            String clause = switch (expression.operator()) {
                case "AND" -> "filter";
                case "OR" -> "should";
                case "NOT" -> "must_not";
                default -> throw new IllegalArgumentException("Invalid validated group operator");
            };
            ArrayNode children = bool.putArray(clause);
            expression.children().forEach(child -> children.add(expression(child)));
            if ("OR".equals(expression.operator())) {
                bool.put("minimum_should_match", 1);
            }
            return root;
        }
        String field = field(expression.property());
        return switch (expression.operator()) {
            case "EQ" -> term(field, expression.value());
            case "NE" -> wrappingBool("must_not", term(field, expression.value()));
            case "GT", "GTE", "LT", "LTE" -> range(field, expression.operator().toLowerCase(), expression.value());
            case "CONTAINS" -> match(field, expression.value());
            case "IN" -> terms(field, expression.value());
            case "EXISTS" -> exists(field);
            default -> throw new IllegalArgumentException("Invalid validated predicate operator");
        };
    }

    /**
     * 谓词字段:{@code updatedAt} 是索引映射里的顶层 date 字段(ObjectSearchDocument.updatedAt),
     * 不是 properties.updatedAt —— 后者只装了声明属性,区间查询会静默命中 0 条。
     * {@code createdAt} 不在索引文档与映射里,显式失败让调用方回退到 PostgreSQL 执行器
     * (那里从 object_record 的列取值),而不是返回一个“静默错误”的空页。
     */
    private String field(String property) {
        if ("updatedAt".equals(property)) {
            return "updatedAt";
        }
        if ("createdAt".equals(property)) {
            throw new ObjectSearchException("OpenSearch index does not carry the system timestamp createdAt");
        }
        return "properties." + property;
    }

    /**
     * 排序字段与谓词字段同源:{@code primaryKey} 是索引顶层 keyword,
     * 其余走 {@link #field},因此 {@code createdAt} 与谓词路径一样显式失败、回退 PostgreSQL。
     * 否则 {@code properties.createdAt} 会变成一个不存在的排序键并静默返回顺序错误的一页。
     */
    private String sortField(String property) {
        if ("primaryKey".equals(property)) {
            return "primaryKey";
        }
        return field(property);
    }

    private ObjectNode term(String field, String value) { return term(field, objectMapper.getNodeFactory().textNode(value)); }
    private ObjectNode term(String field, JsonNode value) {
        ObjectNode root = objectMapper.createObjectNode();
        root.putObject("term").set(field, value);
        return root;
    }
    private ObjectNode terms(String field, JsonNode value) {
        ObjectNode root = objectMapper.createObjectNode();
        root.putObject("terms").set(field, value);
        return root;
    }
    private ObjectNode range(String field, String operator, JsonNode value) {
        ObjectNode root = objectMapper.createObjectNode();
        root.putObject("range").putObject(field).set(operator, value);
        return root;
    }
    private ObjectNode match(String field, JsonNode value) {
        ObjectNode root = objectMapper.createObjectNode();
        root.putObject("match").set(field, value);
        return root;
    }
    private ObjectNode exists(String field) {
        ObjectNode root = objectMapper.createObjectNode();
        root.putObject("exists").put("field", field);
        return root;
    }
    private ObjectNode wrappingBool(String clause, ObjectNode child) {
        ObjectNode root = objectMapper.createObjectNode();
        root.putObject("bool").putArray(clause).add(child);
        return root;
    }

    private HttpResponse<String> exchange(String method, String path, String body, boolean allowNotFound) {
        if (!SAFE_METHODS.contains(method)) {
            throw new IllegalArgumentException("Unsupported OpenSearch method");
        }
        URI uri = properties.getBaseUri().resolve(path);
        HttpRequest.Builder builder = HttpRequest.newBuilder(uri).timeout(properties.getRequestTimeout());
        if (body == null) {
            builder.method(method, HttpRequest.BodyPublishers.noBody());
        } else {
            builder.header("Content-Type", path.endsWith("_bulk") ? "application/x-ndjson" : "application/json")
                    .method(method, HttpRequest.BodyPublishers.ofString(body));
        }
        try {
            HttpResponse<String> response = client.send(builder.build(), HttpResponse.BodyHandlers.ofString());
            if (!allowNotFound && response.statusCode() == 404) {
                throw new ObjectSearchException("OpenSearch resource is unavailable");
            }
            return response;
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            throw new ObjectSearchException("OpenSearch request was interrupted", exception);
        } catch (IOException exception) {
            throw new ObjectSearchException("OpenSearch is unavailable", exception);
        }
    }

    private void requireSuccess(HttpResponse<String> response, String operation) {
        if (response.statusCode() < 200 || response.statusCode() >= 300) {
            throw new ObjectSearchException("OpenSearch " + operation + " failed with status " + response.statusCode());
        }
    }

    private String write(JsonNode value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (IOException exception) {
            throw new ObjectSearchException("OpenSearch request could not be serialized", exception);
        }
    }

    private void validateName(String name) {
        if (name == null || !name.matches("[a-z0-9._-]{1,255}")) {
            throw new IllegalArgumentException("OpenSearch index and alias names must be configuration-safe");
        }
    }
}
