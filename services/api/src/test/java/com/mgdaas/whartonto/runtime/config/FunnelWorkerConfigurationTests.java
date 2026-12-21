package com.mgdaas.whartonto.runtime.config;

import com.mgdaas.whartonto.runtime.service.FunnelWorker;
import com.mgdaas.whartonto.runtime.service.ObjectLinkResolver;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.util.Map;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

class FunnelWorkerConfigurationTests {
    @Test
    void interruptsRunningWorkerTaskWhenApplicationContextCloses() throws Exception {
        var context = new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource(
                "funnel-worker-test",
                Map.of(
                        "whartonto.runtime.funnel.enabled", "true",
                        "whartonto.runtime.funnel.poll-interval", "1h"
                )
        ));
        context.registerBean(FunnelWorker.class, () -> mock(FunnelWorker.class));
        context.registerBean(ObjectLinkResolver.class, () -> mock(ObjectLinkResolver.class));
        context.register(FunnelWorkerConfiguration.class);
        context.refresh();

        ExecutorService executor = context.getBean("funnelWorkerExecutor", ExecutorService.class);
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch interrupted = new CountDownLatch(1);
        executor.execute(() -> {
            started.countDown();
            try {
                new CountDownLatch(1).await();
            } catch (InterruptedException exception) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
        });

        try {
            assertThat(started.await(1, TimeUnit.SECONDS)).isTrue();
            context.close();
            assertThat(interrupted.await(1, TimeUnit.SECONDS)).isTrue();
        } finally {
            executor.shutdownNow();
            context.close();
        }
    }
}
