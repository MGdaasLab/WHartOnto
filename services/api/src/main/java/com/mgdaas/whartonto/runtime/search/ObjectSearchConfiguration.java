package com.mgdaas.whartonto.runtime.search;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.net.http.HttpClient;

@Configuration
@EnableScheduling
@EnableConfigurationProperties(ObjectSearchProperties.class)
public class ObjectSearchConfiguration {
    @Bean
    HttpClient objectSearchHttpClient(ObjectSearchProperties properties) {
        return HttpClient.newBuilder().connectTimeout(properties.getConnectTimeout()).build();
    }

    @Bean
    Long objectSearchPollIntervalMillis(ObjectSearchProperties properties) {
        return properties.getPollInterval().toMillis();
    }
}
