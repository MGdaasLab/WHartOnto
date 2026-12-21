package com.mgdaas.whartonto;

import com.mgdaas.whartonto.ai.harness.event.AgentEventBus;
import com.mgdaas.whartonto.ai.harness.mapper.AgentRunMapper;
import com.mgdaas.whartonto.ai.harness.model.AgentRunEvent;
import com.mgdaas.whartonto.ai.harness.service.AgentRunService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.net.CookieManager;
import java.net.CookiePolicy;
import java.net.HttpCookie;
import java.net.URI;
import java.net.URLDecoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.util.UUID;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * GET /ai/runs/{runId}/events/stream:真 SSE 端点。
 * 先回放 afterSequence 之后的落库事件,再实时推送总线发布;run 终态后流完成、连接收尾。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class AgentRunEventStreamTests {
    private static final String PROJECT_ID = "10000000-0000-0000-0000-000000000001";
    private static final com.mgdaas.whartonto.identity.security.CurrentUser ADMIN =
            new com.mgdaas.whartonto.identity.security.CurrentUser(
                    UUID.fromString("00000000-0000-0000-0000-000000000001"), "admin", "Admin", "a@t.cn", 0);

    @LocalServerPort
    private int port;

    @Autowired
    private AgentRunService runService;
    @Autowired
    private AgentEventBus eventBus;
    @Autowired
    private AgentRunMapper mapper;
    @Autowired
    private JdbcTemplate jdbcTemplate;

    private UUID runId;

    @BeforeEach
    void createARun() {
        jdbcTemplate.update("DELETE FROM ai_agent_invocation");
        jdbcTemplate.update("DELETE FROM ai_agent_event");
        jdbcTemplate.update("DELETE FROM ai_agent_run");
        com.mgdaas.whartonto.identity.security.CurrentUserContext.set(ADMIN);
        runId = runService.create(UUID.fromString(PROJECT_ID), "MODELING", null,
                "CONFIRMATION", null, "流式测试消息", null).id();
        com.mgdaas.whartonto.identity.security.CurrentUserContext.clear();
    }

    @AfterEach
    void completeRun() {
        eventBus.complete(runId);
    }

    @Test
    void streamsReplayedHistoryThenLiveEventsAndCompletesOnTerminal() throws Exception {
        // 历史事件(run_started + user_input 已在 create 时落库)先回放
        // 直播事件:模拟执行器发布 delta
        new Thread(() -> {
            try {
                Thread.sleep(300);
                long seq = mapper.nextEventSequence(runId);
                AgentRunEvent delta = new AgentRunEvent(UUID.randomUUID(), runId,
                        UUID.fromString(PROJECT_ID), seq, "assistant_delta", "{\"delta\":\"正在分析\"}", null);
                mapper.insertEvent(delta);
                eventBus.publish(delta);
                Thread.sleep(200);
                // 终态:cancel 落库 + 总线 complete —— SSE 流应随即收尾
                com.mgdaas.whartonto.identity.security.CurrentUserContext.set(ADMIN);
                runService.cancel(UUID.fromString(PROJECT_ID), runId);
                com.mgdaas.whartonto.identity.security.CurrentUserContext.clear();
                eventBus.complete(runId);
            } catch (Exception ignored) {
                // 测试线程内的时序错误由断言暴露
            }
        }).start();

        AuthenticatedHttpClient auth = authenticatedClient();
        HttpResponse<java.util.stream.Stream<String>> response = auth.client().send(
                HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:%d/api/v1/projects/%s/ai/runs/%s/events/stream?afterSequence=0"
                                .formatted(port, PROJECT_ID, runId)))
                        .header("Accept", "text/event-stream")
                        .header("X-XSRF-TOKEN", auth.csrfToken())
                        .timeout(java.time.Duration.ofSeconds(30))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofLines()
        );

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("text/event-stream");
        String body = response.body().collect(Collectors.joining("\n"));
        // 回放历史
        assertThat(body).contains("\"type\":\"run_started\"");
        assertThat(body).contains("\"type\":\"user_input\"").contains("流式测试消息");
        // 直播 delta
        assertThat(body).contains("\"type\":\"assistant_delta\"").contains("正在分析");
        // 终态后流收尾(HTTP body 正常结束,ofLines 不挂死)
        assertThat(body).contains("\"type\":\"run_status_changed\"");
    }

    @Test
    void afterSequenceSkipsReplayedHistory() throws Exception {
        Thread canceller = new Thread(() -> {
            try {
                Thread.sleep(300);
                com.mgdaas.whartonto.identity.security.CurrentUserContext.set(ADMIN);
                runService.cancel(UUID.fromString(PROJECT_ID), runId);
                com.mgdaas.whartonto.identity.security.CurrentUserContext.clear();
                eventBus.complete(runId);
            } catch (Exception ignored) {
            }
        });
        canceller.start();

        AuthenticatedHttpClient auth = authenticatedClient();
        HttpResponse<java.util.stream.Stream<String>> response = auth.client().send(
                HttpRequest.newBuilder()
                        .uri(URI.create("http://127.0.0.1:%d/api/v1/projects/%s/ai/runs/%s/events/stream?afterSequence=1"
                                .formatted(port, PROJECT_ID, runId)))
                        .header("Accept", "text/event-stream")
                        .header("X-XSRF-TOKEN", auth.csrfToken())
                        .timeout(java.time.Duration.ofSeconds(30))
                        .GET()
                        .build(),
                HttpResponse.BodyHandlers.ofLines()
        );

        assertThat(response.statusCode()).isEqualTo(200);
        String body = response.body().collect(Collectors.joining("\n"));
        // afterSequence=1 跳过 run_started(序列1),user_input(序列2)仍回放
        assertThat(body).doesNotContain("\"type\":\"run_started\"");
        assertThat(body).contains("\"type\":\"user_input\"");
        assertThat(body).contains("\"type\":\"run_status_changed\"");
    }

    // ---- auth helpers(模式照 VibeModelingStreamControllerTests) ----

    private AuthenticatedHttpClient authenticatedClient() throws Exception {
        URI baseUri = URI.create("http://127.0.0.1:%d".formatted(port));
        CookieManager cookieManager = new CookieManager(null, CookiePolicy.ACCEPT_ALL);
        HttpClient client = HttpClient.newBuilder().cookieHandler(cookieManager).build();
        client.send(
                HttpRequest.newBuilder().uri(baseUri.resolve("/api/v1/auth/config")).GET().build(),
                HttpResponse.BodyHandlers.discarding()
        );
        String csrfCookieValue = cookieManager.getCookieStore().get(baseUri).stream()
                .filter(cookie -> "XSRF-TOKEN".equals(cookie.getName()))
                .map(HttpCookie::getValue)
                .findFirst()
                .orElseThrow();
        String csrfToken = URLDecoder.decode(csrfCookieValue, StandardCharsets.UTF_8);
        HttpResponse<String> response = client.send(
                HttpRequest.newBuilder()
                        .uri(baseUri.resolve("/api/v1/auth/session"))
                        .header("Content-Type", "application/json")
                        .header("X-XSRF-TOKEN", csrfToken)
                        .POST(HttpRequest.BodyPublishers.ofString("{\"username\":\"admin\",\"password\":\"admin\"}"))
                        .build(),
                HttpResponse.BodyHandlers.ofString()
        );
        assertThat(response.statusCode()).isEqualTo(200);
        return new AuthenticatedHttpClient(client, baseUri, csrfToken);
    }

    private record AuthenticatedHttpClient(HttpClient client, URI baseUri, String csrfToken) {
    }
}
