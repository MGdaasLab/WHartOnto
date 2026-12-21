package com.mgdaas.whartonto.identity.session;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
class AuthSessionConfiguration {
    @Bean
    Clock authSessionClock() {
        return Clock.systemUTC();
    }
}
