package com.mgdaas.whartonto.runtime.config;

import com.mgdaas.whartonto.runtime.service.FunnelWorker;
import com.mgdaas.whartonto.runtime.service.ObjectLinkResolver;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.annotation.Scheduled;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.atomic.AtomicBoolean;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
@EnableConfigurationProperties({FunnelWorkerProperties.class, ObjectLinkResolverProperties.class})
public class FunnelWorkerConfiguration {
    @Bean("funnelWorkerPollIntervalMillis")
    long funnelWorkerPollIntervalMillis(FunnelWorkerProperties properties) {
        return properties.getPollInterval().toMillis();
    }

    @Bean("objectLinkResolverPollIntervalMillis")
    long objectLinkResolverPollIntervalMillis(ObjectLinkResolverProperties properties) {
        return properties.getPollInterval().toMillis();
    }

    @Bean
    @ConditionalOnProperty(prefix = "whartonto.runtime.funnel", name = "enabled", havingValue = "true", matchIfMissing = true)
    FunnelScheduledRunner funnelScheduledRunner(
            FunnelWorker worker,
            @Qualifier("funnelWorkerExecutor") ExecutorService executor
    ) {
        return new FunnelScheduledRunner(worker, executor);
    }

    @Bean(name = "funnelWorkerExecutor", destroyMethod = "shutdownNow")
    @ConditionalOnProperty(prefix = "whartonto.runtime.funnel", name = "enabled", havingValue = "true", matchIfMissing = true)
    ExecutorService funnelWorkerExecutor() {
        return Executors.newSingleThreadExecutor(runnable ->
                Thread.ofPlatform().name("funnel-worker").daemon(true).unstarted(runnable)
        );
    }

    @Bean
    @ConditionalOnProperty(prefix = "whartonto.runtime.link-resolver", name = "enabled", havingValue = "true", matchIfMissing = true)
    ObjectLinkResolverScheduledRunner objectLinkResolverScheduledRunner(ObjectLinkResolver resolver) {
        return new ObjectLinkResolverScheduledRunner(resolver);
    }

    static final class FunnelScheduledRunner {
        private final FunnelWorker worker;
        private final ExecutorService executor;
        private final AtomicBoolean running = new AtomicBoolean();

        FunnelScheduledRunner(FunnelWorker worker, ExecutorService executor) {
            this.worker = worker;
            this.executor = executor;
        }

        @Scheduled(fixedDelayString = "#{@funnelWorkerPollIntervalMillis}")
        void poll() {
            if (!running.compareAndSet(false, true)) {
                return;
            }
            try {
                executor.execute(() -> {
                    try {
                        worker.poll();
                    } finally {
                        running.set(false);
                    }
                });
            } catch (RejectedExecutionException exception) {
                running.set(false);
            }
        }
    }

    static final class ObjectLinkResolverScheduledRunner {
        private final ObjectLinkResolver resolver;

        ObjectLinkResolverScheduledRunner(ObjectLinkResolver resolver) {
            this.resolver = resolver;
        }

        @Scheduled(fixedDelayString = "#{@objectLinkResolverPollIntervalMillis}")
        void poll() {
            resolver.poll();
        }
    }
}
