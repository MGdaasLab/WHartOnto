package com.mgdaas.whartonto.action.service;

import com.mgdaas.whartonto.action.api.ActionDtos.WebhookSideEffect;
import com.mgdaas.whartonto.action.mapper.ActionMapper;
import com.mgdaas.whartonto.action.model.ActionSideEffect;
import com.mgdaas.whartonto.action.model.ActionType;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Polls due action side effects, claims them by lease, dispatches over HTTP,
 * and applies the outcome: 2xx → DISPATCHED; 4xx → REJECTED (permanent);
 * 5xx/IO/timeout → FAILED with exponential backoff; attempts ≥ max → DEAD.
 */
@Component
public class ActionSideEffectWorker {

    private static final Logger log = LoggerFactory.getLogger(ActionSideEffectWorker.class);

    private final ActionMapper actionMapper;
    private final ActionTypeService typeService;
    private final HttpWebhookDispatcher dispatcher;
    private final ActionSideEffectProperties properties;

    public ActionSideEffectWorker(ActionMapper actionMapper,
                                  ActionTypeService typeService,
                                  HttpWebhookDispatcher dispatcher,
                                  ActionSideEffectProperties properties) {
        this.actionMapper = actionMapper;
        this.typeService = typeService;
        this.dispatcher = dispatcher;
        this.properties = properties;
    }

    @Scheduled(fixedDelayString = "#{@actionSideEffectPollIntervalMillis}")
    @Transactional
    public void poll() {
        if (!properties.isEnabled()) {
            return;
        }
        LocalDateTime now = LocalDateTime.now();
        List<ActionSideEffect> due = actionMapper.findDueActionSideEffects(now, properties.getBatchSize());
        if (due.isEmpty()) {
            return;
        }
        String owner = "worker-" + UUID.randomUUID().toString().substring(0, 8);
        LocalDateTime leaseUntil = now.plus(properties.getPollInterval().multipliedBy(5));
        actionMapper.claimActionSideEffects(
                due.stream().map(ActionSideEffect::getId).toList(), owner, leaseUntil);

        for (ActionSideEffect effect : due) {
            try {
                dispatchOne(effect);
            } catch (Exception exception) {
                log.warn("side effect {} dispatch crashed", effect.getId(), exception);
                fail(effect, exception.getMessage() == null ? "crashed" : exception.getMessage());
            }
        }
    }

    void dispatchOne(ActionSideEffect effect) {
        // resolve the webhook definition from the owning run's action type
        ActionType type = actionMapper.findActionType(effect.getProjectId(),
                actionMapper.findActionRun(effect.getProjectId(), effect.getActionRunId())
                        .orElseThrow(() -> new IllegalStateException("run missing"))
                        .getActionTypeId())
                .orElseThrow(() -> new IllegalStateException("action type missing"));
        List<WebhookSideEffect> webhooks = typeService.readJson(type.getSideEffectsJson(),
                new com.fasterxml.jackson.core.type.TypeReference<List<WebhookSideEffect>>() {
                });
        // match by payload identity: the row stores the rendered payload of one declared webhook
        WebhookSideEffect webhook = webhooks.stream()
                .filter(candidate -> effect.getPayloadJson() != null
                        && effect.getPayloadJson().contains(candidate.event() == null ? "" : candidate.event()))
                .findFirst()
                .orElseGet(() -> webhooks.isEmpty() ? null : webhooks.getFirst());
        if (webhook == null) {
            // definition no longer declares this webhook: permanent reject to avoid an immortal retry row
            actionMapper.completeActionSideEffect(effect.getProjectId(), effect.getId(), "REJECTED",
                    LocalDateTime.now(), "webhook removed from action type definition");
            return;
        }

        HttpWebhookDispatcher.DispatchOutcome outcome =
                dispatcher.dispatch(effect, webhook, properties.getWebhookTimeout());
        if (outcome.success()) {
            actionMapper.completeActionSideEffect(effect.getProjectId(), effect.getId(), "DISPATCHED",
                    LocalDateTime.now(), null);
            return;
        }
        if (outcome.permanentFailure()) {
            actionMapper.completeActionSideEffect(effect.getProjectId(), effect.getId(), "REJECTED",
                    LocalDateTime.now(), outcome.error());
            return;
        }
        fail(effect, outcome.error());
    }

    private void fail(ActionSideEffect effect, String error) {
        int attempts = effect.getAttempts() + 1;
        String status = attempts >= Math.max(1, effect.getMaxAttempts()) ? "DEAD" : "FAILED";
        LocalDateTime nextAttempt = LocalDateTime.now().plus(
                properties.getBackoffBase().multipliedBy((long) Math.pow(2, Math.max(0, attempts - 1))));
        actionMapper.failActionSideEffect(effect.getProjectId(), effect.getId(), attempts, status,
                nextAttempt, error);
    }

    @Configuration
    @EnableConfigurationProperties(ActionSideEffectProperties.class)
    static class WorkerConfiguration {
        @Bean
        Long actionSideEffectPollIntervalMillis(ActionSideEffectProperties properties) {
            return properties.getPollInterval().toMillis();
        }
    }
}
