package com.mgdaas.whartonto.identity.model;

import java.util.UUID;

public record LocalIdentityView(
        UUID userId,
        UUID identityId,
        String loginName,
        String passwordHash,
        String passwordAlgorithm,
        boolean forceChange,
        String systemRole,
        int securityVersion
) {
    public LocalIdentityView(UUID userId, UUID identityId, String loginName, String passwordHash,
                             String passwordAlgorithm, Boolean forceChange, String systemRole,
                             Integer securityVersion) {
        this(userId, identityId, loginName, passwordHash, passwordAlgorithm,
                forceChange != null && forceChange, systemRole,
                securityVersion == null ? 0 : securityVersion);
    }
}
