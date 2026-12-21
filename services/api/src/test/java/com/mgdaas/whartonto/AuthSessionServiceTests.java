package com.mgdaas.whartonto;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.common.error.AppException;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import com.mgdaas.whartonto.identity.config.AuthProperties;
import com.mgdaas.whartonto.identity.mapper.AuthIdentityMapper;
import com.mgdaas.whartonto.identity.mapper.UserAccountMapper;
import com.mgdaas.whartonto.identity.model.AuthRuntimeState;
import com.mgdaas.whartonto.identity.model.UserAccount;
import com.mgdaas.whartonto.identity.session.AuthRuntimeStateService;
import com.mgdaas.whartonto.identity.session.AuthSession;
import com.mgdaas.whartonto.identity.session.AuthSessionCookieService;
import com.mgdaas.whartonto.identity.session.AuthSessionService;
import com.mgdaas.whartonto.identity.session.InMemoryAuthSessionRepository;
import com.mgdaas.whartonto.identity.session.RedisAuthSessionRepository;
import jakarta.servlet.http.Cookie;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.RedisScript;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class AuthSessionServiceTests {
    private static final UUID USER_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");
    private static final Instant START = Instant.parse("2026-07-17T00:00:00Z");

    @Mock
    private AuthIdentityMapper identityMapper;
    @Mock
    private UserAccountMapper userAccountMapper;

    private MutableClock clock;
    private AuthProperties properties;
    private InMemoryAuthSessionRepository repository;
    private AuthRuntimeStateService runtimeStateService;
    private AuthSessionService service;

    @BeforeEach
    void setUp() {
        clock = new MutableClock(START);
        properties = new AuthProperties();
        properties.getSession().setIdleTimeout(Duration.ofMinutes(30));
        properties.getSession().setAbsoluteTimeout(Duration.ofHours(8));
        repository = new InMemoryAuthSessionRepository(clock);
        runtimeStateService = new AuthRuntimeStateService(identityMapper, repository, properties);
        service = new AuthSessionService(
                repository, identityMapper, userAccountMapper, runtimeStateService, properties, clock);
        lenient().when(identityMapper.findRuntimeState())
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LOCAL", 4L)));
        lenient().when(userAccountMapper.findActiveById(USER_ID)).thenReturn(Optional.of(activeUser(2)));
    }

    @Test
    void createsResolvesAndRefreshesAnOpaqueSession() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);

        assertThat(created.id()).isNotBlank().doesNotContain(USER_ID.toString());
        assertThat(service.resolve(created.id())).contains(created);

        clock.advance(Duration.ofMinutes(10));
        AuthSession refreshed = service.resolve(created.id()).orElseThrow();
        assertThat(refreshed.lastAccessAt()).isEqualTo(clock.instant());
        assertThat(refreshed.idleExpiresAt()).isEqualTo(clock.instant().plus(Duration.ofMinutes(30)));
        assertThat(refreshed.absoluteExpiresAt()).isEqualTo(created.absoluteExpiresAt());
    }

    @Test
    void expiresSessionAtIdleTimeoutAndAuditsOnlyItsHash() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        clock.advance(Duration.ofMinutes(30));

        assertThat(service.resolve(created.id())).isEmpty();
        assertThat(repository.find(created.id())).isEmpty();
        verifyAudit("SESSION_EXPIRED", "IDLE_TIMEOUT", created.id());
    }

    @Test
    void expiresSessionAtAbsoluteTimeoutEvenAfterRecentAccess() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        for (int refresh = 0; refresh < 19; refresh++) {
            clock.advance(Duration.ofMinutes(25));
            assertThat(service.resolve(created.id())).isPresent();
        }
        clock.advance(Duration.ofMinutes(5));

        assertThat(service.resolve(created.id())).isEmpty();
        verifyAudit("SESSION_EXPIRED", "ABSOLUTE_TIMEOUT", created.id());
    }

    @Test
    void rejectsSessionWhenAuthenticationEpochChanges() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        when(identityMapper.findRuntimeState())
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LOCAL", 5L)));

        assertThat(service.resolve(created.id())).isEmpty();
        verifyAudit("SESSION_EXPIRED", "AUTH_EPOCH_CHANGED", created.id());
    }

    @Test
    void rejectsSessionWhenUserSecurityVersionChangesOrUserIsInactive() {
        AuthSession versioned = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        when(userAccountMapper.findActiveById(USER_ID)).thenReturn(Optional.of(activeUser(3)));
        assertThat(service.resolve(versioned.id())).isEmpty();
        verifyAudit("SESSION_EXPIRED", "SECURITY_VERSION_CHANGED", versioned.id());

        when(userAccountMapper.findActiveById(USER_ID)).thenReturn(Optional.empty());
        AuthSession inactive = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        assertThat(service.resolve(inactive.id())).isEmpty();
        verifyAudit("SESSION_EXPIRED", "USER_INACTIVE", inactive.id());
    }

    @Test
    void revokesOneUserOrAllSessionsWithoutAuditingRawIdentifiers() {
        AuthSession first = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        AuthSession second = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);

        service.revoke(first.id(), "LOGOUT");
        assertThat(service.resolve(first.id())).isEmpty();
        assertThat(service.resolve(second.id())).isPresent();
        verifyAudit("SESSION_REVOKED", "LOGOUT", first.id());

        service.revokeUserSessions(USER_ID, "PASSWORD_CHANGED");
        assertThat(service.resolve(second.id())).isEmpty();

        AuthSession third = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        service.revokeAll("AUTH_STRATEGY_CHANGED");
        assertThat(service.resolve(third.id())).isEmpty();
    }

    @Test
    void anInFlightTouchCannotRecreateARevokedSession() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        AuthSession staleRead = repository.find(created.id()).orElseThrow();
        AuthSession refreshed = new AuthSession(
                staleRead.id(), staleRead.userId(), staleRead.strategy(), staleRead.authEpoch(),
                staleRead.securityVersion(), staleRead.createdAt(), START.plusSeconds(60),
                START.plusSeconds(1860), staleRead.absoluteExpiresAt());

        assertThat(repository.remove(staleRead)).contains(staleRead);
        assertThat(repository.touch(staleRead, refreshed)).isEmpty();
        assertThat(repository.find(created.id())).isEmpty();
    }

    @Test
    void createsAndClearsTheHardenedSessionCookie() {
        properties.getSession().setCookieSecure(true);
        AuthSessionCookieService cookies = new AuthSessionCookieService(properties);
        MockHttpServletResponse response = new MockHttpServletResponse();

        cookies.write(response, "opaque-value");
        String header = response.getHeader("Set-Cookie");
        assertThat(header)
                .contains("WHARTONTO_SESSION=opaque-value", "Path=/", "Max-Age=28800", "Secure", "HttpOnly", "SameSite=Lax");

        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setCookies(new Cookie("ignored", "x"), new Cookie("WHARTONTO_SESSION", "opaque-value"));
        assertThat(cookies.read(request)).contains("opaque-value");

        MockHttpServletResponse cleared = new MockHttpServletResponse();
        cookies.clear(cleared);
        assertThat(cleared.getHeader("Set-Cookie"))
                .contains("WHARTONTO_SESSION=", "Path=/", "Max-Age=0", "Secure", "HttpOnly", "SameSite=Lax");
    }

    @Test
    void synchronizesConfiguredStrategyByIncrementingEpochAndRevokingSessions() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        properties.setStrategy(AuthStrategyType.LOCAL);
        when(identityMapper.findRuntimeState())
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LEGACY", 7L)))
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LOCAL", 8L)));
        when(identityMapper.updateRuntimeStrategyAndIncrementEpoch("LOCAL", "LEGACY", 7L)).thenReturn(1);

        runtimeStateService.synchronizeConfiguredStrategy();

        verify(identityMapper).updateRuntimeStrategyAndIncrementEpoch("LOCAL", "LEGACY", 7L);
        assertThat(repository.find(created.id())).isEmpty();
        assertThat(runtimeStateService.requireCurrent().authEpoch()).isEqualTo(8L);
    }

    @Test
    void losingRuntimeStrategySynchronizerDoesNotDeleteSessions() {
        AuthSession created = service.create(USER_ID, AuthStrategyType.LOCAL, 4L, 2);
        when(identityMapper.findRuntimeState())
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LEGACY", 7L)))
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LOCAL", 8L)));
        when(identityMapper.updateRuntimeStrategyAndIncrementEpoch("LOCAL", "LEGACY", 7L)).thenReturn(0);

        runtimeStateService.synchronizeConfiguredStrategy();

        assertThat(repository.find(created.id())).contains(created);
    }

    @Test
    void runtimeStrategySynchronizationFailsClosedAfterConflictingCas() {
        when(identityMapper.findRuntimeState())
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LEGACY", 7L)))
                .thenReturn(Optional.of(new AuthRuntimeState(1, "LEGACY", 8L)));
        when(identityMapper.updateRuntimeStrategyAndIncrementEpoch("LOCAL", "LEGACY", 7L)).thenReturn(0);

        assertThatThrownBy(runtimeStateService::synchronizeConfiguredStrategy)
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo("AUTH_RUNTIME_STATE_CONFLICT");
    }

    @Test
    void leavesMatchingRuntimeStateAloneAndFailsClosedWhenItIsMissing() {
        runtimeStateService.synchronizeConfiguredStrategy();
        verify(identityMapper, never()).updateRuntimeStrategyAndIncrementEpoch(anyString(), anyString(), anyLong());

        when(identityMapper.findRuntimeState()).thenReturn(Optional.empty());
        assertThatThrownBy(runtimeStateService::requireCurrent)
                .isInstanceOf(AppException.class)
                .extracting(exception -> ((AppException) exception).getErrorCode())
                .isEqualTo("AUTH_RUNTIME_STATE_MISSING");
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void redisRepositoryUsesAtomicScriptsAndExpiryOrderedIndexes() {
        StringRedisTemplate redis = org.mockito.Mockito.mock(StringRedisTemplate.class);
        ObjectMapper objectMapper = new ObjectMapper().findAndRegisterModules();
        when(redis.execute(any(RedisScript.class), any(java.util.List.class), any(Object[].class)))
                .thenReturn("1");
        RedisAuthSessionRepository redisRepository =
                new RedisAuthSessionRepository(redis, objectMapper, clock);
        AuthSession session = new AuthSession(
                "raw-secret-session-id", USER_ID, AuthStrategyType.LOCAL, 4L, 2,
                START, START, START.plusSeconds(1800), START.plusSeconds(7200));

        redisRepository.save(session);

        ArgumentCaptor<RedisScript> script = ArgumentCaptor.forClass(RedisScript.class);
        ArgumentCaptor<java.util.List<String>> keys = ArgumentCaptor.forClass(java.util.List.class);
        verify(redis).execute(script.capture(), keys.capture(), any(Object[].class));
        assertThat(script.getValue().getScriptAsString())
                .contains("ZADD", "ZREMRANGEBYSCORE", "ZREVRANGE", "PEXPIREAT");
        assertThat(keys.getValue())
                .contains("whartonto:auth:user:" + USER_ID, "whartonto:auth:sessions")
                .allMatch(key -> !key.contains(session.id()));
    }

    @Test
    @SuppressWarnings({"unchecked", "rawtypes"})
    void redisRepositoryEvictsLegacyPreUpgradeOidcSessionWithoutThrowing() {
        StringRedisTemplate redis = org.mockito.Mockito.mock(StringRedisTemplate.class);
        org.springframework.data.redis.core.ValueOperations<String, String> values =
                org.mockito.Mockito.mock(org.springframework.data.redis.core.ValueOperations.class);
        org.springframework.data.redis.core.ZSetOperations<String, String> zsets =
                org.mockito.Mockito.mock(org.springframework.data.redis.core.ZSetOperations.class);
        when(redis.opsForValue()).thenReturn(values);
        when(redis.opsForZSet()).thenReturn(zsets);
        String legacyJson = """
                {"userId":"%s","strategy":"OIDC","authEpoch":4,"securityVersion":2,"oidcIssuer":"http://keycloak","encryptedTokens":"abc","createdAt":"2026-07-16T08:00:00Z","lastAccessAt":"2026-07-16T08:00:00Z","idleExpiresAt":"2026-07-16T08:30:00Z","absoluteExpiresAt":"2026-07-16T16:00:00Z"}
                """.formatted(USER_ID);
        when(values.get(anyString())).thenReturn(legacyJson);

        RedisAuthSessionRepository redisRepository =
                new RedisAuthSessionRepository(redis, new ObjectMapper().findAndRegisterModules(), clock);

        assertThat(redisRepository.find("legacy-oidc-cookie")).isEmpty();
        verify(redis).delete(any(java.util.Collection.class));
        verify(zsets).remove(eq("whartonto:auth:sessions"), anyString());
    }

    private void verifyAudit(String eventType, String reason, String rawSessionId) {
        ArgumentCaptor<String> hash = ArgumentCaptor.forClass(String.class);
        verify(identityMapper).insertSessionAudit(
                any(UUID.class), eq(USER_ID), hash.capture(), eq(eventType), eq("LOCAL"), eq(reason));
        assertThat(hash.getValue()).hasSize(64).doesNotContain(rawSessionId);
    }

    private static UserAccount activeUser(int securityVersion) {
        UserAccount user = new UserAccount();
        user.setId(USER_ID);
        user.setStatus("ACTIVE");
        user.setSecurityVersion(securityVersion);
        return user;
    }

    private static final class MutableClock extends Clock {
        private Instant instant;

        private MutableClock(Instant instant) {
            this.instant = instant;
        }

        void advance(Duration duration) {
            instant = instant.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return instant;
        }
    }
}
