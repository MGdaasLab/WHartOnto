package com.mgdaas.whartonto.identity.session;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import java.time.Instant;
import java.util.UUID;

public record AuthSession(
        String id,
        UUID userId,
        AuthStrategyType strategy,
        long authEpoch,
        int securityVersion,
        Instant createdAt,
        Instant lastAccessAt,
        Instant idleExpiresAt,
        Instant absoluteExpiresAt
) {
}
