package com.stefankabasaj.courtly.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stefankabasaj.courtly.exception.BusinessException;
import com.stefankabasaj.courtly.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Claims a request key in Redis and replays its completed response on retries.
 * Keys are scoped per caller and checked against a request fingerprint. An
 * unfinished claim expires after one minute; completed responses live for 24 hours.
 */
@Component
@RequiredArgsConstructor
public class IdempotencyService {

    static final String KEY_PREFIX = "courtly:idempotency:";
    static final Duration IN_PROGRESS_TTL = Duration.ofMinutes(1);
    static final Duration RESULT_TTL = Duration.ofHours(24);

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{8,100}");

    // A worker may finish after its claim expires. Only the current owner may mutate the key.
    private static final DefaultRedisScript<Long> COMPLETE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            redis.call('SET', KEYS[1], ARGV[2], 'PX', ARGV[3])
            return 1
            """, Long.class);

    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>("""
            if redis.call('GET', KEYS[1]) ~= ARGV[1] then return 0 end
            return redis.call('DEL', KEYS[1])
            """, Long.class);

    private final StringRedisTemplate redis;
    private final ObjectMapper objectMapper;

    public record Outcome<T>(T result, boolean replayed) {}

    record Entry(String fingerprint, String result, String owner) {
        boolean isCompleted() {
            return result != null;
        }
    }

    /**
     * @param scope       whose key this is (e.g. "payment:<userId>") - keys never collide across users
     * @param fingerprint what the request was, to tell a real repeat from a reused key
     */
    public <T> Outcome<T> execute(String scope, String key, String fingerprint, Class<T> type, Supplier<T> action) {
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new BusinessException("Idempotency-Key must be 8-100 characters: letters, digits, '-' or '_'.");
        }
        String redisKey = KEY_PREFIX + scope + ":" + key;

        String claim = toJson(new Entry(fingerprint, null, UUID.randomUUID().toString()));
        Boolean claimed = redis.opsForValue().setIfAbsent(redisKey, claim, IN_PROGRESS_TTL);
        if (!Boolean.TRUE.equals(claimed)) {
            return replay(redisKey, fingerprint, type);
        }

        T result;
        try {
            result = action.get();
        } catch (RuntimeException e) {
            // Do not delete a successor\'s claim, or hide the original application failure.
            try {
                redis.execute(RELEASE, List.of(redisKey), claim);
            } catch (RuntimeException cleanupFailure) {
                e.addSuppressed(cleanupFailure);
            }
            throw e;
        }
        redis.execute(COMPLETE, List.of(redisKey), claim,
                toJson(new Entry(fingerprint, toJson(result), null)), Long.toString(RESULT_TTL.toMillis()));
        return new Outcome<>(result, false);
    }

    private <T> Outcome<T> replay(String redisKey, String fingerprint, Class<T> type) {
        String stored = redis.opsForValue().get(redisKey);
        if (stored == null) {
            // The claim may expire between SET NX and GET; ask the caller to retry.
            throw new ConflictException("Please retry this request.");
        }
        Entry entry = fromJson(stored, Entry.class);
        if (!entry.fingerprint().equals(fingerprint)) {
            throw new BusinessException("This Idempotency-Key was already used for a different request.");
        }
        if (!entry.isCompleted()) {
            throw new ConflictException("A request with this Idempotency-Key is still being processed.");
        }
        return new Outcome<>(fromJson(entry.result(), type), true);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize " + value.getClass().getSimpleName(), e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt idempotency entry", e);
        }
    }
}
