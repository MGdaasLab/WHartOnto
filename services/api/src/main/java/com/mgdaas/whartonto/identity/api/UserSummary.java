package com.mgdaas.whartonto.identity.api;

import com.mgdaas.whartonto.identity.model.UserAccount;

import java.util.UUID;

public record UserSummary(
        UUID id,
        String username,
        String displayName,
        String email,
        String avatarUrl
) {
    public static UserSummary from(UserAccount user) {
        return new UserSummary(user.getId(), user.getUsername(), user.getDisplayName(), user.getEmail(), user.getAvatarUrl());
    }
}
