package com.mgdaas.whartonto.identity.model;

import java.time.LocalDateTime;
import java.util.UUID;

public record UserIdentity(
        UUID id,
        UUID userId,
        String identityType,
        String loginName,
        String issuer,
        String subject,
        String sourceStatus,
        LocalDateTime lastLoginAt,
        LocalDateTime synchronizedAt,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
}
