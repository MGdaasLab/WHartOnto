package com.mgdaas.whartonto.identity.model;

import java.time.LocalDateTime;
import java.util.UUID;

public record LocalCredential(
        UUID userIdentityId,
        String passwordHash,
        String passwordAlgorithm,
        int credentialVersion,
        boolean forceChange,
        LocalDateTime passwordChangedAt,
        LocalDateTime updatedAt
) {
}
