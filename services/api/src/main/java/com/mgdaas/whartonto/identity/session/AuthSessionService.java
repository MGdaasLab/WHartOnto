package com.mgdaas.whartonto.identity.session;

import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.AuthRuntimeState;
import com.mgdaas.whartonto.identity.model.UserAccount;
import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class AuthSessionService {
    private static final SecureRandom SECURE_RANDOM = new SecureRandom();

    private final AuthSessionRepository repository;
    private final AuthIdentityMapper identityMapper;
    private final UserAccountMapper userAccountMapper;
    private final AuthRuntimeStateService runtimeStateService;
    private final AuthProperties properties;
    private final Clock clock;

    public AuthSessionService(
            AuthSessionRepository repository,
            AuthIdentityMapper identityMapper,
            UserAccountMapper userAccountMapper,
            AuthRuntimeStateService runtimeStateService,
            AuthProperties properties,
            Clock clock
    ) {
        this.repository = repository;
        this.identityMapper = identityMapper;
        this.userAccountMapper = userAccountMapper;
        this.runtimeStateService = runtimeStateService;
        this.properties = properties;
        this.clock = clock;
    }

    public AuthSession create(
            UUID userId,
            AuthStrategyType strategy,
            long authEpoch,
            int securityVersion
    ) {
        return create(userId, strategy, authEpoch, securityVersion, "LOGIN");
    }

    public AuthSession create(
            UUID userId,
            AuthStrategyType strategy,
            long authEpoch,
            int securityVersion,
            String loginReason
    ) {
        Instant now = clock.instant();
        Instant absoluteExpiry = now.plus(properties.getSession().getAbsoluteTimeout());
        AuthSession session = new AuthSession(
                newSessionId(),
                userId,
                strategy,
                authEpoch,
                securityVersion,
                now,
                now,
                minimum(now.plus(properties.getSession().getIdleTimeout()), absoluteExpiry),
                absoluteExpiry);
        repository.save(session);
        audit(session, "SESSION_CREATED", loginReason);
        return session;
    }

    /** Loads a session without idle refresh, user checks, or expiry mutation. */
    public Optional<AuthSession> find(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }
        return repository.find(sessionId);
    }

    public Optional<AuthSession> resolve(String sessionId) {
        if (sessionId == null || sessionId.isBlank()) {
            return Optional.empty();
        }
        Optional<AuthSession> found = repository.find(sessionId);
        if (found.isEmpty()) {
            return Optional.empty();
        }

        AuthSession session = found.get();
        Instant now = clock.instant();
        if (!now.isBefore(session.absoluteExpiresAt())) {
            return expire(session, "ABSOLUTE_TIMEOUT");
        }
        if (!now.isBefore(session.idleExpiresAt())) {
            return expire(session, "IDLE_TIMEOUT");
        }

        AuthRuntimeState runtime = runtimeStateService.requireCurrent();
        if (session.authEpoch() != runtime.authEpoch()) {
            return expire(session, "AUTH_EPOCH_CHANGED");
        }
        if (!session.strategy().name().equals(runtime.activeStrategy())) {
            return expire(session, "AUTH_STRATEGY_CHANGED");
        }

        Optional<UserAccount> activeUser = userAccountMapper.findActiveById(session.userId());
        if (activeUser.isEmpty()) {
            return expire(session, "USER_INACTIVE");
        }
        if (activeUser.get().getSecurityVersion() != session.securityVersion()) {
            return expire(session, "SECURITY_VERSION_CHANGED");
        }

        return touch(session, now);
    }

    private Optional<AuthSession> touch(AuthSession session, Instant now) {
        AuthSession refreshed = new AuthSession(
                session.id(),
                session.userId(),
                session.strategy(),
                session.authEpoch(),
                session.securityVersion(),
                session.createdAt(),
                now,
                minimum(now.plus(properties.getSession().getIdleTimeout()), session.absoluteExpiresAt()),
                session.absoluteExpiresAt());
        return repository.touch(session, refreshed);
    }

    public void revoke(String sessionId, String reason) {
        if (sessionId == null || sessionId.isBlank()) {
            return;
        }
        repository.find(sessionId).flatMap(repository::remove).ifPresent(session -> {
            audit(session, "SESSION_REVOKED", reason);
        });
    }

    public void revokeUserSessions(UUID userId, String reason) {
        repository.deleteByUserId(userId);
        identityMapper.insertSessionAudit(
                UUID.randomUUID(), userId, null, "SESSION_REVOKED",
                properties.getStrategy().name(), reason);
    }

    public void revokeAll(String reason) {
        repository.deleteAll();
        identityMapper.insertSessionAudit(
                UUID.randomUUID(), null, null, "SESSION_REVOKED",
                properties.getStrategy().name(), reason);
    }

    private Optional<AuthSession> expire(AuthSession session, String reason) {
        repository.remove(session).ifPresent(removed -> audit(removed, "SESSION_EXPIRED", reason));
        return Optional.empty();
    }

    private void audit(AuthSession session, String eventType, String reason) {
        identityMapper.insertSessionAudit(
                UUID.randomUUID(), session.userId(), SessionIdHash.sha256(session.id()),
                eventType, session.strategy().name(), reason);
    }

    private static Instant minimum(Instant first, Instant second) {
        return first.isBefore(second) ? first : second;
    }

    private static String newSessionId() {
        byte[] bytes = new byte[32];
        SECURE_RANDOM.nextBytes(bytes);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }
}
