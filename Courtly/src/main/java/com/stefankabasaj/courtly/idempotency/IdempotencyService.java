package com.stefankabasaj.courtly.idempotency;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.stefankabasaj.courtly.exception.BusinessException;
import com.stefankabasaj.courtly.exception.ConflictException;
import lombok.RequiredArgsConstructor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.function.Supplier;
import java.util.regex.Pattern;

/**
 * Persists the request fingerprint and response in the same transaction as the
 * simulated payment. A competing insert waits for the first transaction to
 * commit or roll back. There is no cache lease or post-commit replay write.
 */
@Component
@RequiredArgsConstructor
public class IdempotencyService {

    private static final Pattern VALID_KEY = Pattern.compile("[A-Za-z0-9_-]{8,100}");

    private final JdbcTemplate jdbc;
    private final ObjectMapper objectMapper;

    public record Outcome<T>(T result, boolean replayed) {}
    record Entry(String fingerprint, String response) {}

    @Transactional
    public <T> Outcome<T> execute(String scope, String key, String fingerprint, Class<T> type, Supplier<T> action) {
        if (key == null || !VALID_KEY.matcher(key).matches()) {
            throw new BusinessException("Idempotency-Key must be 8-100 characters: letters, digits, '-' or '_'.");
        }

        // A key may be reused only after the documented retention period.
        jdbc.update("""
                delete from courtly.payment_idempotency
                where scope = ? and request_key = ? and expires_at <= clock_timestamp()
                """, scope, key);
        int claimed = jdbc.update("""
                insert into courtly.payment_idempotency (scope, request_key, fingerprint, expires_at)
                values (?, ?, ?, clock_timestamp() + interval '24 hours')
                on conflict (scope, request_key) do nothing
                """, scope, key, fingerprint);

        if (claimed == 0) {
            var entries = jdbc.query("""
                    select fingerprint, response from courtly.payment_idempotency
                    where scope = ? and request_key = ? and expires_at > clock_timestamp()
                    for update
                    """, (rs, row) -> new Entry(rs.getString(1), rs.getString(2)), scope, key);
            if (entries.isEmpty() || entries.getFirst().response() == null) {
                throw new ConflictException("Please retry this request.");
            }
            Entry entry = entries.getFirst();
            if (!entry.fingerprint().equals(fingerprint)) {
                throw new BusinessException("This Idempotency-Key was already used for a different request.");
            }
            return new Outcome<>(fromJson(entry.response(), type), true);
        }

        T result = action.get();
        int updated = jdbc.update("""
                update courtly.payment_idempotency
                set response = ?, expires_at = clock_timestamp() + interval '24 hours'
                where scope = ? and request_key = ?
                """, toJson(result), scope, key);
        if (updated != 1) {
            throw new IllegalStateException("Payment replay record was not persisted");
        }
        return new Outcome<>(result, false);
    }

    /** Bounded cleanup; replicas skip rows locked by active requests. */
    @Scheduled(fixedDelay = 60 * 60 * 1000)
    @Transactional
    public void deleteExpired() {
        jdbc.update("""
                delete from courtly.payment_idempotency
                where (scope, request_key) in (
                    select scope, request_key from courtly.payment_idempotency
                    where expires_at <= clock_timestamp()
                    order by expires_at limit 1000 for update skip locked
                )
                """);
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Could not serialize payment response", e);
        }
    }

    private <T> T fromJson(String json, Class<T> type) {
        try {
            return objectMapper.readValue(json, type);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("Corrupt payment replay record", e);
        }
    }
}
