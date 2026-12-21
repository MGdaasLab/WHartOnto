package com.mgdaas.whartonto.runtime.search;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.TextNode;
import com.sun.net.httpserver.HttpServer;
import com.mgdaas.whartonto.runtime.query.QueryExpression;
import com.mgdaas.whartonto.runtime.query.QuerySort;
import com.mgdaas.whartonto.runtime.query.ValidatedObjectQuery;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class OpenSearchObjectSearchGatewayTests {
    private HttpServer server;
    private final List<String> requests = new ArrayList<>();
    private OpenSearchObjectSearchGateway gateway;

    @BeforeEach
    void setUp() throws Exception {
        server = HttpServer.create(new InetSocketAddress(0), 0);
        server.createContext("/", exchange -> {
            String body = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            requests.add(exchange.getRequestMethod() + " " + exchange.getRequestURI() + "\n" + body);
            String response = exchange.getRequestURI().getPath().endsWith("/_search")
                    ? "{\"hits\":{\"total\":{\"value\":1},\"hits\":[{\"_id\":\"10000000-0000-0000-0000-000000000003\",\"_source\":{\"objectId\":\"10000000-0000-0000-0000-000000000003\"}}]}}"
                    : "{\"errors\":false,\"items\":[]}";
            exchange.sendResponseHeaders(200, response.getBytes(StandardCharsets.UTF_8).length);
            exchange.getResponseBody().write(response.getBytes(StandardCharsets.UTF_8));
            exchange.close();
        });
        server.start();
        ObjectSearchProperties properties = new ObjectSearchProperties();
        properties.setBaseUri(URI.create("http://127.0.0.1:" + server.getAddress().getPort()));
        properties.setRequestTimeout(Duration.ofSeconds(2));
        gateway = new OpenSearchObjectSearchGateway(HttpClient.newHttpClient(), new ObjectMapper().findAndRegisterModules(), properties);
    }

    @AfterEach
    void tearDown() { server.stop(0); }

    @Test
    void scopesSearchAndWritesNdjsonWithTrailingNewline() {
        UUID projectId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        SearchCandidates candidates = gateway.search(new ValidatedObjectQuery(
                projectId, typeId, "alpha", null, List.of(new QuerySort("updatedAt", "DESC")), 0, 20, Map.of()
        ));
        UUID objectId = UUID.randomUUID();
        gateway.bulk(List.of(new ObjectSearchDocument(projectId, typeId, objectId, "C-1",
                new ObjectMapper().createObjectNode().put("name", "Alpha"), "Alpha", 1, LocalDateTime.now())), List.of());

        assertThat(candidates.objectIds()).containsExactly(UUID.fromString("10000000-0000-0000-0000-000000000003"));
        assertThat(requests.get(0)).contains(projectId.toString(), typeId.toString(), "multi_match", "updatedAt");
        assertThat(requests.get(1)).startsWith("POST /_bulk").endsWith("\n");
        assertThat(requests.get(1)).contains("\"_id\":\"" + objectId + "\"");
    }

    @Test
    void translatesSystemTimestampPredicatesToTheirIndexedField() {
        UUID projectId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        QueryExpression where = new QueryExpression("GROUP", "AND", null, null, List.of(
                new QueryExpression("PREDICATE", "GTE", "updatedAt", TextNode.valueOf("2026-09-01"), List.of()),
                new QueryExpression("PREDICATE", "LT", "updatedAt", TextNode.valueOf("2026-09-02"), List.of())
        ));

        gateway.search(new ValidatedObjectQuery(projectId, typeId, null, where, List.of(), 0, 20, Map.of()));

        // updatedAt 是索引映射里的顶层 date 字段(ObjectSearchDocument.updatedAt),
        // 不是 properties.updatedAt;否则区间查询落在空的扁平字段上会静默返回 0 条
        assertThat(requests.get(0)).contains("\"range\":{\"updatedAt\":{\"gte\":\"2026-09-01\"}}");
        assertThat(requests.get(0)).contains("\"range\":{\"updatedAt\":{\"lt\":\"2026-09-02\"}}");
        assertThat(requests.get(0)).doesNotContain("properties.updatedAt");
    }

    @Test
    void failsLoudlyForSystemTimestampsTheIndexDoesNotCarry() {
        UUID projectId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        ValidatedObjectQuery query = new ValidatedObjectQuery(projectId, typeId, null,
                new QueryExpression("PREDICATE", "GTE", "createdAt", TextNode.valueOf("2026-09-01"), List.of()),
                List.of(), 0, 20, Map.of());

        // createdAt 不在索引文档/映射里:必须显式失败,让调用方回退到 PostgreSQL 执行器,
        // 而不是当成 0 条命中返回一个"静默错误"的空页
        assertThatThrownBy(() -> gateway.search(query))
                .isInstanceOf(ObjectSearchException.class)
                .hasMessageContaining("createdAt");
    }

    @Test
    void failsLoudlyWhenAskedToSortByASystemTimestampTheIndexDoesNotCarry() {
        UUID projectId = UUID.randomUUID();
        UUID typeId = UUID.randomUUID();
        ValidatedObjectQuery query = new ValidatedObjectQuery(projectId, typeId, null, null,
                List.of(new QuerySort("createdAt", "ASC")), 0, 20, Map.of());

        // 排序路径必须和谓词路径一致:properties.createdAt 不在索引里,
        // 把它当排序键会静默返回顺序错误的一页,必须抛出让调用方回退到 PostgreSQL 执行器(那里读记录列)
        assertThatThrownBy(() -> gateway.search(query))
                .isInstanceOf(ObjectSearchException.class)
                .hasMessageContaining("createdAt");
    }
}
