package com.mgdaas.whartonto.identity.session;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReference;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(prefix = "whartonto.auth.session", name = "store", havingValue = "memory")
public class InMemoryAuthSessionRepository implements AuthSessionRepository {
    private final Map<String, StoredSession> sessions = new ConcurrentHashMap<>();

    public InMemoryAuthSessionRepository(Clock clock) {
        // Keep the clock in the constructor so production and tests use the same repository wiring.
        // Expiration is evaluated by AuthSessionService, which also records the expiry audit event.
    }

    @Override
    public synchronized void save(AuthSession session) {
        String hash = SessionIdHash.sha256(session.id());
        sessions.put(hash, StoredSession.from(session));
    }

    @Override
    public synchronized Optional<AuthSession> find(String sessionId) {
        String hash = SessionIdHash.sha256(sessionId);
        StoredSession stored = sessions.get(hash);
        if (stored == null) {
            return Optional.empty();
        }
        return Optional.of(stored.restore(sessionId));
    }

    @Override
    public synchronized Optional<AuthSession> touch(AuthSession expected, AuthSession refreshed) {
        String hash = SessionIdHash.sha256(expected.id());
        AtomicReference<StoredSession> result = new AtomicReference<>();
        sessions.computeIfPresent(hash, (key, current) -> {
            if (current.equals(StoredSession.from(expected))) {
                result.set(StoredSession.from(refreshed));
                return result.get();
            }
            result.set(current);
            return current;
        });
        StoredSession current = result.get();
        return current == null ? Optional.empty() : Optional.of(current.restore(expected.id()));
    }

    @Override
    public synchronized boolean replace(AuthSession expected, AuthSession replacement) {
        String hash = SessionIdHash.sha256(expected.id());
        StoredSession current = sessions.get(hash);
        if (current == null || !current.equals(StoredSession.from(expected))) {
            return false;
        }
        sessions.put(hash, StoredSession.from(replacement));
        return true;
    }

    @Override
    public synchronized Optional<AuthSession> remove(AuthSession expected) {
        return remove(expected.id());
    }

    @Override
    public synchronized Optional<AuthSession> remove(String sessionId) {
        String hash = SessionIdHash.sha256(sessionId);
        StoredSession removed = sessions.remove(hash);
        if (removed == null) {
            return Optional.empty();
        }
        return Optional.of(removed.restore(sessionId));
    }

    @Override
    public synchronized void delete(String sessionId) {
        remove(sessionId);
    }

    @Override
    public synchronized void deleteByUserId(UUID userId) {
        for (Map.Entry<String, StoredSession> entry : new ArrayList<>(sessions.entrySet())) {
            if (entry.getValue().userId().equals(userId)) {
                sessions.remove(entry.getKey(), entry.getValue());
            }
        }
    }

    @Override
    public synchronized void deleteAll() {
        sessions.clear();
    }

    private record StoredSession(
            UUID userId,
            AuthStrategyType strategy,
            long authEpoch,
            int securityVersion,
            Instant createdAt,
            Instant lastAccessAt,
            Instant idleExpiresAt,
            Instant absoluteExpiresAt
    ) {
        static StoredSession from(AuthSession session) {
            return new StoredSession(
                    session.userId(), session.strategy(), session.authEpoch(), session.securityVersion(),
                    session.createdAt(), session.lastAccessAt(), session.idleExpiresAt(), session.absoluteExpiresAt());
        }

        AuthSession restore(String sessionId) {
            return new AuthSession(
                    sessionId, userId, strategy, authEpoch, securityVersion,
                    createdAt, lastAccessAt, idleExpiresAt, absoluteExpiresAt);
        }
    }
}
