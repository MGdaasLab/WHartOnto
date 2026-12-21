package com.mgdaas.whartonto.identity.session;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.mgdaas.whartonto.identity.auth.AuthStrategyType;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Repository;

@Repository
@ConditionalOnProperty(
        prefix = "whartonto.auth.session",
        name = "store",
        havingValue = "redis",
        matchIfMissing = true)
public class RedisAuthSessionRepository implements AuthSessionRepository {
    private static final String SESSION_PREFIX = "whartonto:auth:session:";
    private static final String EXPIRY_PREFIX = "whartonto:auth:expiry:";
    private static final String USER_PREFIX = "whartonto:auth:user:";
    private static final String SESSION_INDEX = "whartonto:auth:sessions";
    private static final Duration EXPIRY_AUDIT_GRACE = Duration.ofMinutes(15);

    private static final DefaultRedisScript<String> SAVE_SCRIPT = script("""
            local now = tonumber(ARGV[3])
            local absoluteExpiry = tonumber(ARGV[6])
            redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2])
            redis.call('SET', KEYS[2], ARGV[1], 'PX', ARGV[4])
            redis.call('ZREMRANGEBYSCORE', KEYS[3], '-inf', now)
            redis.call('ZREMRANGEBYSCORE', KEYS[4], '-inf', now)
            redis.call('ZADD', KEYS[3], absoluteExpiry, ARGV[5])
            redis.call('ZADD', KEYS[4], absoluteExpiry, ARGV[5])
            local function retainUntilLatestMember(key)
              local latest = redis.call('ZREVRANGE', key, 0, 0, 'WITHSCORES')
              if #latest >= 2 then
                redis.call('PEXPIREAT', key, tonumber(latest[2]))
              else
                redis.call('DEL', key)
              end
            end
            retainUntilLatestMember(KEYS[3])
            retainUntilLatestMember(KEYS[4])
            return '1'
            """);

    private static final DefaultRedisScript<String> TOUCH_SCRIPT = script("""
            local current = redis.call('GET', KEYS[1])
            if not current then
              return ''
            end
            if current ~= ARGV[1] then
              return current
            end
            redis.call('SET', KEYS[1], ARGV[2], 'KEEPTTL')
            if redis.call('EXISTS', KEYS[2]) == 1 then
              redis.call('SET', KEYS[2], ARGV[2], 'KEEPTTL')
            end
            return ARGV[2]
            """);

    private static final DefaultRedisScript<String> REPLACE_SCRIPT = script("""
            local current = redis.call('GET', KEYS[1])
            if not current then
              return '0'
            end
            if current ~= ARGV[1] then
              return '0'
            end
            redis.call('SET', KEYS[1], ARGV[2], 'KEEPTTL')
            if redis.call('EXISTS', KEYS[2]) == 1 then
              redis.call('SET', KEYS[2], ARGV[2], 'KEEPTTL')
            end
            return '1'
            """);

    private static final DefaultRedisScript<String> REMOVE_SCRIPT = script("""
            local current = redis.call('GET', KEYS[1])
            if not current then
              current = redis.call('GET', KEYS[2])
            end
            if not current then
              return ''
            end
            redis.call('DEL', KEYS[1], KEYS[2])
            redis.call('ZREM', KEYS[3], ARGV[1])
            redis.call('ZREM', KEYS[4], ARGV[1])
            redis.call('ZREMRANGEBYSCORE', KEYS[3], '-inf', ARGV[2])
            redis.call('ZREMRANGEBYSCORE', KEYS[4], '-inf', ARGV[2])
            return current
            """);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;
    private final Clock clock;

    public RedisAuthSessionRepository(StringRedisTemplate redis, ObjectMapper objectMapper, Clock clock) {
        this.redis = redis;
        this.objectMapper = objectMapper;
        this.clock = clock;
    }

    @Override
    public void save(AuthSession session) {
        Duration ttl = Duration.between(clock.instant(), session.absoluteExpiresAt());
        if (ttl.isZero() || ttl.isNegative()) {
            delete(session.id());
            return;
        }
        String hash = SessionIdHash.sha256(session.id());
        String json = serialize(StoredSession.from(session));
        redis.execute(
                SAVE_SCRIPT,
                List.of(sessionKey(hash), expiryKey(hash), userKey(session.userId()), SESSION_INDEX),
                json,
                Long.toString(ttl.toMillis()),
                Long.toString(clock.millis()),
                Long.toString(ttl.plus(EXPIRY_AUDIT_GRACE).toMillis()),
                hash,
                Long.toString(session.absoluteExpiresAt().toEpochMilli()));
    }

    @Override
    public Optional<AuthSession> find(String sessionId) {
        String hash = SessionIdHash.sha256(sessionId);
        String json = redis.opsForValue().get(sessionKey(hash));
        if (json == null) {
            json = redis.opsForValue().get(expiryKey(hash));
        }
        if (json == null || json.isBlank()) {
            return Optional.empty();
        }
        Optional<StoredSession> stored = tryDeserialize(json);
        if (stored.isEmpty()) {
            evictUnreadableHash(hash);
            return Optional.empty();
        }
        return Optional.of(stored.get().restore(sessionId));
    }

    @Override
    public Optional<AuthSession> touch(AuthSession expected, AuthSession refreshed) {
        String hash = SessionIdHash.sha256(expected.id());
        String result = redis.execute(
                TOUCH_SCRIPT,
                List.of(sessionKey(hash), expiryKey(hash)),
                serialize(StoredSession.from(expected)),
                serialize(StoredSession.from(refreshed)));
        return result == null || result.isBlank()
                ? Optional.empty()
                : Optional.of(deserialize(result).restore(expected.id()));
    }

    @Override
    public boolean replace(AuthSession expected, AuthSession replacement) {
        String hash = SessionIdHash.sha256(expected.id());
        String result = redis.execute(
                REPLACE_SCRIPT,
                List.of(sessionKey(hash), expiryKey(hash)),
                serialize(StoredSession.from(expected)),
                serialize(StoredSession.from(replacement)));
        return "1".equals(result);
    }

    @Override
    public Optional<AuthSession> remove(AuthSession expected) {
        String hash = SessionIdHash.sha256(expected.id());
        String result = redis.execute(
                REMOVE_SCRIPT,
                List.of(sessionKey(hash), expiryKey(hash), userKey(expected.userId()), SESSION_INDEX),
                hash,
                Long.toString(clock.millis()));
        if (result == null || result.isBlank()) {
            return Optional.empty();
        }
        return Optional.of(deserialize(result).restore(expected.id()));
    }

    @Override
    public Optional<AuthSession> remove(String sessionId) {
        return find(sessionId).flatMap(this::remove);
    }

    @Override
    public void delete(String sessionId) {
        remove(sessionId);
    }

    @Override
    public void deleteByUserId(UUID userId) {
        String userKey = userKey(userId);
        Set<String> hashes = redis.opsForZSet().range(userKey, 0, -1);
        if (hashes != null) {
            for (String hash : hashes) {
                String json = firstPresent(sessionKey(hash), expiryKey(hash));
                if (json != null) {
                    Optional<StoredSession> stored = tryDeserialize(json);
                    if (stored.isPresent()) {
                        removeHash(hash, stored.get().userId());
                    } else {
                        evictUnreadableHash(hash);
                    }
                } else {
                    redis.opsForZSet().remove(SESSION_INDEX, hash);
                }
            }
        }
        redis.delete(userKey);
    }

    @Override
    public void deleteAll() {
        Set<String> hashes = redis.opsForZSet().range(SESSION_INDEX, 0, -1);
        if (hashes != null) {
            for (String hash : hashes) {
                String json = firstPresent(sessionKey(hash), expiryKey(hash));
                if (json == null) {
                    continue;
                }
                Optional<StoredSession> stored = tryDeserialize(json);
                if (stored.isPresent()) {
                    removeHash(hash, stored.get().userId());
                } else {
                    redis.delete(List.of(sessionKey(hash), expiryKey(hash)));
                }
            }
        }
        redis.delete(SESSION_INDEX);
    }

    private void evictUnreadableHash(String hash) {
        redis.delete(List.of(sessionKey(hash), expiryKey(hash)));
        redis.opsForZSet().remove(SESSION_INDEX, hash);
    }

    private Optional<StoredSession> tryDeserialize(String json) {
        try {
            StoredSession stored = objectMapper.readValue(json, StoredSession.class);
            if (stored == null || stored.userId() == null || stored.strategy() == null) {
                return Optional.empty();
            }
            return Optional.of(stored);
        } catch (JsonProcessingException exception) {
            return Optional.empty();
        }
    }

    private String firstPresent(String first, String second) {
        String value = redis.opsForValue().get(first);
        return value == null ? redis.opsForValue().get(second) : value;
    }

    private void removeHash(String hash, UUID userId) {
        redis.execute(
                REMOVE_SCRIPT,
                List.of(sessionKey(hash), expiryKey(hash), userKey(userId), SESSION_INDEX),
                hash,
                Long.toString(clock.millis()));
    }

    private String serialize(StoredSession session) {
        try {
            return objectMapper.writeValueAsString(session);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to serialize authentication session", exception);
        }
    }

    private StoredSession deserialize(String json) {
        try {
            return objectMapper.readValue(json, StoredSession.class);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("Unable to deserialize authentication session", exception);
        }
    }

    private static DefaultRedisScript<String> script(String source) {
        return new DefaultRedisScript<>(source, String.class);
    }

    private static String sessionKey(String hash) {
        return SESSION_PREFIX + hash;
    }

    private static String expiryKey(String hash) {
        return EXPIRY_PREFIX + hash;
    }

    private static String userKey(UUID userId) {
        return USER_PREFIX + userId;
    }

    @JsonIgnoreProperties(ignoreUnknown = true)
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
