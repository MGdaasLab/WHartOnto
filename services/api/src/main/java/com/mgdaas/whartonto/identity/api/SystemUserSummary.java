package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.identity.model.UserAccount;

import java.time.LocalDateTime;
import java.util.UUID;

/**
 * hasLocalCredential: 该账号是否持有 ACTIVE 的 LOCAL 凭据。
 * LDAP 目录账号为 false —— 它们没有本地密码，「重置密码」不适用。
 */
public record SystemUserSummary(
        UUID id,
        String username,
        String displayName,
        String email,
        String status,
        String systemRole,
        Boolean hasLocalCredential,
        LocalDateTime createdAt,
        LocalDateTime updatedAt
) {
    public static SystemUserSummary from(UserAccount user, boolean hasLocalCredential) {
        return new SystemUserSummary(
                user.getId(),
                user.getUsername(),
                user.getDisplayName(),
                user.getEmail(),
                user.getStatus(),
                user.getSystemRole(),
                hasLocalCredential,
                user.getCreatedAt(),
                user.getUpdatedAt()
        );
    }
}
