package com.mgdaas.whartonto.identity.session;

import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.model.AuthRuntimeState;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Service;

@Service
@Order(Ordered.LOWEST_PRECEDENCE)
public class AuthRuntimeStateService implements ApplicationRunner {
    private final AuthIdentityMapper identityMapper;
    private final AuthSessionRepository sessionRepository;
    private final AuthProperties properties;

    public AuthRuntimeStateService(
            AuthIdentityMapper identityMapper,
            AuthSessionRepository sessionRepository,
            AuthProperties properties
    ) {
        this.identityMapper = identityMapper;
        this.sessionRepository = sessionRepository;
        this.properties = properties;
    }

    @Override
    public void run(ApplicationArguments args) {
        synchronizeConfiguredStrategy();
    }

    public AuthRuntimeState requireCurrent() {
        return identityMapper.findRuntimeState()
                .orElseThrow(() -> new AppException(
                        "AUTH_RUNTIME_STATE_MISSING",
                        "Authentication runtime state is missing"));
    }

    public void synchronizeConfiguredStrategy() {
        AuthRuntimeState current = requireCurrent();
        String configured = properties.getStrategy().name();
        if (configured.equals(current.activeStrategy())) {
            return;
        }
        int updated = identityMapper.updateRuntimeStrategyAndIncrementEpoch(
                configured, current.activeStrategy(), current.authEpoch());
        if (updated == 1) {
            sessionRepository.deleteAll();
            return;
        }
        AuthRuntimeState observed = requireCurrent();
        if (!configured.equals(observed.activeStrategy())) {
            throw new AppException(
                    "AUTH_RUNTIME_STATE_CONFLICT",
                    "Authentication strategy changed concurrently");
        }
    }
}
