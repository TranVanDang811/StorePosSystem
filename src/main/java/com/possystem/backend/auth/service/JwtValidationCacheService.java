package com.possystem.backend.auth.service;

import com.possystem.backend.auth.repository.InvalidatedTokenRepository;
import com.possystem.backend.common.cache.CacheProperties;
import com.possystem.backend.common.cache.RedisCircuitBreaker;
import com.possystem.backend.common.enums.UserStatus;
import com.possystem.backend.user.repository.UserRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Short-TTL Redis cache backing per-request JWT revocation and user status validation.
 * Writes through on logout/refresh/password-change/status-change so revocations take effect immediately
 * without forcing every HTTP request to execute 2 MySQL round-trips.
 */
@Slf4j
@Service
public class JwtValidationCacheService {

    private static final String REVOKED_KEY_PREFIX = "pos:auth:revoked:";
    private static final String AUTH_STATE_KEY_PREFIX = "pos:auth:state:";
    private static final Duration VALID_TOKEN_CACHE_TTL = Duration.ofSeconds(30);
    private static final Duration REVOKED_TOKEN_DEFAULT_TTL = Duration.ofHours(1);
    private static final Duration AUTH_STATE_CACHE_TTL = Duration.ofSeconds(30);

    private final ObjectProvider<StringRedisTemplate> redisTemplateProvider;
    private final RedisCircuitBreaker circuitBreaker;
    private final CacheProperties cacheProperties;

    public JwtValidationCacheService(
            ObjectProvider<StringRedisTemplate> redisTemplateProvider,
            RedisCircuitBreaker circuitBreaker,
            CacheProperties cacheProperties) {
        this.redisTemplateProvider = redisTemplateProvider;
        this.circuitBreaker = circuitBreaker;
        this.cacheProperties = cacheProperties;
    }

    public boolean isTokenRevoked(String jti, InvalidatedTokenRepository invalidatedTokenRepository) {
        if (jti == null || jti.isBlank() || invalidatedTokenRepository == null) {
            return false;
        }
        String key = REVOKED_KEY_PREFIX + jti;
        String cached = readRedis(key);
        if ("1".equals(cached)) {
            return true;
        }
        if ("0".equals(cached)) {
            return false;
        }

        boolean revoked = invalidatedTokenRepository.existsById(jti);
        writeRedis(key, revoked ? "1" : "0", revoked ? REVOKED_TOKEN_DEFAULT_TTL : VALID_TOKEN_CACHE_TTL);
        return revoked;
    }

    public void markTokenRevoked(String jti, Date expiryTime) {
        if (jti == null || jti.isBlank()) {
            return;
        }
        long ttlSeconds = 3600L;
        if (expiryTime != null) {
            long diff = (expiryTime.getTime() - System.currentTimeMillis()) / 1000L;
            ttlSeconds = Math.max(60L, Math.min(86400L, diff + 60L));
        }
        writeRedis(REVOKED_KEY_PREFIX + jti, "1", Duration.ofSeconds(ttlSeconds));
    }

    public AuthState getUserAuthState(String username, UserRepository userRepository) {
        if (username == null || username.isBlank() || userRepository == null) {
            return null;
        }
        String key = AUTH_STATE_KEY_PREFIX + username.trim().toLowerCase(Locale.ROOT);
        String cached = readRedis(key);
        if (cached != null) {
            return parseAuthState(cached);
        }

        List<Object[]> rows = userRepository.findAuthStateByUsername(username);
        if (rows == null || rows.isEmpty()) {
            writeRedis(key, "MISSING|0", AUTH_STATE_CACHE_TTL);
            return null;
        }

        Object[] row = rows.get(0);
        UserStatus status = (row[0] instanceof UserStatus s) ? s : null;
        LocalDateTime pwdChangedAt = (row[1] instanceof LocalDateTime ldt) ? ldt : null;
        long pwdEpochMs = pwdChangedAt != null
                ? pwdChangedAt.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
                : -1L;

        String serialized = (status != null ? status.name() : "NULL") + "|" + pwdEpochMs;
        writeRedis(key, serialized, AUTH_STATE_CACHE_TTL);
        return new AuthState(status, pwdEpochMs >= 0 ? pwdEpochMs : null);
    }

    public void evictUserAuthState(String username) {
        if (username == null || username.isBlank()) {
            return;
        }
        StringRedisTemplate redis = getUsableRedis();
        if (redis == null) {
            return;
        }
        try {
            redis.delete(AUTH_STATE_KEY_PREFIX + username.trim().toLowerCase(Locale.ROOT));
            circuitBreaker.recordSuccess();
        } catch (Exception ex) {
            circuitBreaker.recordFailure(ex);
        }
    }

    private String readRedis(String key) {
        StringRedisTemplate redis = getUsableRedis();
        if (redis == null) {
            return null;
        }
        try {
            String value = redis.opsForValue().get(key);
            circuitBreaker.recordSuccess();
            return value;
        } catch (Exception ex) {
            circuitBreaker.recordFailure(ex);
            return null;
        }
    }

    private void writeRedis(String key, String value, Duration ttl) {
        StringRedisTemplate redis = getUsableRedis();
        if (redis == null) {
            return;
        }
        try {
            redis.opsForValue().set(key, value, ttl);
            circuitBreaker.recordSuccess();
        } catch (Exception ex) {
            circuitBreaker.recordFailure(ex);
        }
    }

    private StringRedisTemplate getUsableRedis() {
        if (cacheProperties != null && !cacheProperties.isEnabled()) {
            return null;
        }
        if (circuitBreaker != null && !circuitBreaker.allowRequest()) {
            return null;
        }
        return redisTemplateProvider != null ? redisTemplateProvider.getIfAvailable() : null;
    }

    private AuthState parseAuthState(String serialized) {
        if ("MISSING|0".equals(serialized)) {
            return null;
        }
        int sep = serialized.indexOf('|');
        if (sep <= 0) {
            return null;
        }
        String statusPart = serialized.substring(0, sep);
        String tsPart = serialized.substring(sep + 1);
        UserStatus status = null;
        if (!"NULL".equals(statusPart)) {
            try {
                status = UserStatus.valueOf(statusPart);
            } catch (IllegalArgumentException ignored) {
            }
        }
        Long pwdEpochMs = null;
        try {
            long parsed = Long.parseLong(tsPart);
            if (parsed >= 0L) {
                pwdEpochMs = parsed;
            }
        } catch (NumberFormatException ignored) {
        }
        return new AuthState(status, pwdEpochMs);
    }

    public record AuthState(UserStatus status, Long passwordChangedEpochMs) {
    }
}
