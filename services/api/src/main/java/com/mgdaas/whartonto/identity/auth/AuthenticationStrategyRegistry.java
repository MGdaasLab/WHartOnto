package com.mgdaas.whartonto.identity.auth;

import com.mgdaas.whartonto.identity.config.AuthProperties;
import java.util.List;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

/** Resolves the one authentication strategy allowed by deployment configuration. */
@Component
public class AuthenticationStrategyRegistry implements InitializingBean {
    private final AuthProperties properties;
    private final List<AuthenticationStrategy> strategies;
    private AuthenticationStrategy active;

    public AuthenticationStrategyRegistry(
            AuthProperties properties,
            List<AuthenticationStrategy> strategies
    ) {
        this.properties = properties;
        this.strategies = strategies == null ? List.of() : List.copyOf(strategies);
    }

    @Override
    public void afterPropertiesSet() {
        AuthStrategyType configured = properties.getStrategy();
        List<AuthenticationStrategy> matches = strategies.stream()
                .filter(strategy -> strategy.type() == configured)
                .toList();
        if (matches.isEmpty()) {
            throw new IllegalStateException(configured + " strategy is not installed");
        }
        if (matches.size() > 1) {
            throw new IllegalStateException(
                    "Multiple authentication strategies are installed for " + configured);
        }
        active = matches.getFirst();
    }

    public AuthenticationStrategy active() {
        if (active == null) {
            throw new IllegalStateException("Authentication strategy registry has not been initialized");
        }
        return active;
    }
}
