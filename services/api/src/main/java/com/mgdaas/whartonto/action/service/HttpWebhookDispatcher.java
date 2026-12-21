package com.mgdaas.whartonto.action.service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.action.model.ActionSideEffect;
import com.mgdaas.whartonto.action.model.ActionType;
import com.mgdaas.whartonto.action.api.ActionDtos.WebhookSideEffect;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

/**
 * Dispatches a webhook side effect over HTTP. Success: 2xx.
 * Permanent failure (no retry): 4xx. Retryable: 5xx / IO / timeout.
 */
@Component
public class HttpWebhookDispatcher {

    private static final Logger log = LoggerFactory.getLogger(HttpWebhookDispatcher.class);

    private final HttpClient httpClient;
    private final ObjectMapper objectMapper;

    public HttpWebhookDispatcher(ObjectMapper objectMapper) {
        this.httpClient = HttpClient.newBuilder()
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(Duration.ofSeconds(10))
                .build();
        this.objectMapper = objectMapper;
    }

    public record DispatchOutcome(boolean success, boolean permanentFailure, String error) {
    }

    /**
     * @param effect    the outbox row carrying the finalized payload
     * @param webhook   the definition-time webhook config (method/headers/hmac)
     */
    public DispatchOutcome dispatch(ActionSideEffect effect, WebhookSideEffect webhook, Duration timeout) {
        String url = webhook.url();
        String method = (webhook.method() == null ? "POST" : webhook.method()).toUpperCase();
        String payload = effect.getPayloadJson();
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url))
                    .timeout(timeout)
                    .header("Content-Type", "application/json");
            if (!"GET".equals(method)) {
                request.method(method, HttpRequest.BodyPublishers.ofString(payload, StandardCharsets.UTF_8));
            } else {
                request.method("GET", HttpRequest.BodyPublishers.noBody());
            }
            if (webhook.headersJson() != null && !webhook.headersJson().isBlank()) {
                JsonNode headers = objectMapper.readTree(webhook.headersJson());
                headers.fieldNames().forEachRemaining(name ->
                        request.header(name, headers.get(name).asText()));
            }
            if (webhook.hmacSecret() != null && !webhook.hmacSecret().isBlank() && !"GET".equals(method)) {
                request.header("X-Whartonto-Signature", "sha256=" + hmacSha256(payload, webhook.hmacSecret()));
            }
            HttpResponse<String> response = httpClient.send(request.build(), HttpResponse.BodyHandlers.ofString());
            int status = response.statusCode();
            if (status >= 200 && status < 300) {
                return new DispatchOutcome(true, false, null);
            }
            String error = "HTTP " + status + " " + response.body();
            if (status >= 400 && status < 500) {
                return new DispatchOutcome(false, true, error);
            }
            return new DispatchOutcome(false, false, error);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
            return new DispatchOutcome(false, false, "interrupted");
        } catch (Exception exception) {
            log.debug("webhook dispatch failed for side effect {}", effect.getId(), exception);
            return new DispatchOutcome(false, false, exception.getClass().getSimpleName() + ": "
                    + exception.getMessage());
        }
    }

    private String hmacSha256(String payload, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return HexFormat.of().formatHex(mac.doFinal(payload.getBytes(StandardCharsets.UTF_8)));
    }
}
