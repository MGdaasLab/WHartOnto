package com.mgdaas.whartonto.identity.security;

import com.mgdaas.whartonto.common.error.AppException;

import java.util.Optional;
import java.util.UUID;

public final class CurrentUserContext {
    private static final ThreadLocal<CurrentUser> CURRENT_USER = new ThreadLocal<>();

    private CurrentUserContext() {
    }

    public static void set(CurrentUser currentUser) {
        CURRENT_USER.set(currentUser);
    }

    public static Optional<CurrentUser> current() {
        return Optional.ofNullable(CURRENT_USER.get());
    }

    public static UUID requireUserId() {
        return requireCurrent().id();
    }

    public static CurrentUser requireCurrent() {
        return current()
                .orElseThrow(() -> new AppException("AUTH_UNAUTHORIZED", "Authentication is required"));
    }

    public static void clear() {
        CURRENT_USER.remove();
    }
}
