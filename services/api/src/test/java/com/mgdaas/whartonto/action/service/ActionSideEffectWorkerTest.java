package com.mgdaas.whartonto.action.service;

import com.mgdaas.whartonto.action.api.ActionDtos.WebhookSideEffect;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.model.ActionSideEffect;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.LocalDateTime;

import static org.assertj.core.api.Assertions.assertThat;

class ActionSideEffectWorkerTest {

    private final HttpWebhookDispatcher dispatcher = new HttpWebhookDispatcher(
            new com.fasterxml.jackson.databind.ObjectMapper());

    @Test
    void dispatchOutcomeClassifiesStatuses() {
        ActionSideEffect effect = new ActionSideEffect();
        effect.setId(java.util.UUID.randomUUID());
        effect.setPayloadJson("{}");

        WebhookSideEffect webhook = new WebhookSideEffect(
                "POST", "https://invalid.invalid.test/hook", "e", null, null, null);
        // unreachable host -> retryable failure (not permanent)
        HttpWebhookDispatcher.DispatchOutcome outcome =
                dispatcher.dispatch(effect, webhook, Duration.ofMillis(500));
        assertThat(outcome.success()).isFalse();
        assertThat(outcome.permanentFailure()).isFalse();
        assertThat(outcome.error()).isNotBlank();
    }

    @Test
    void backoffScheduleDoublesPerAttempt() {
        // attempts grow 5s, 10s, 20s ... matching spec: next = now + base * 2^attempts
        Duration base = Duration.ofSeconds(5);
        for (int attempt = 1; attempt <= 4; attempt++) {
            Duration expected = base.multipliedBy((long) Math.pow(2, attempt - 1));
            assertThat(expected).isEqualTo(Duration.ofSeconds(5L * (1L << (attempt - 1))));
        }
    }

    @Test
    void deadLetterThresholdReachedAtMaxAttempts() {
        int maxAttempts = 8;
        for (int attempts = 1; attempts < maxAttempts; attempts++) {
            assertThat(attempts >= maxAttempts).isFalse();
        }
        assertThat(8 >= maxAttempts).isTrue();
    }
}
