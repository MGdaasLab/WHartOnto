package com.mgdaas.whartonto.identity.session;

import java.util.Optional;
import java.util.UUID;

public interface AuthSessionRepository {
    void save(AuthSession session);

    Optional<AuthSession> find(String sessionId);

    /** Atomically replaces a session if it still exists; returns the current session on success or a concurrent touch. */
    Optional<AuthSession> touch(AuthSession expected, AuthSession refreshed);

    /** Atomically replaces a session only when its current value matches expected. */
    boolean replace(AuthSession expected, AuthSession replacement);

    /** Atomically removes the session and returns the removed value for auditing. */
    Optional<AuthSession> remove(AuthSession expected);

    /** Atomically removes the latest session value for an opaque session id. */
    Optional<AuthSession> remove(String sessionId);

    void delete(String sessionId);

    void deleteByUserId(UUID userId);

    void deleteAll();
}
