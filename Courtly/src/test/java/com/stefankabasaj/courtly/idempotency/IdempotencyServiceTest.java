package com.stefankabasaj.courtly.idempotency;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.stefankabasaj.courtly.exception.BusinessException;
import com.stefankabasaj.courtly.repository.PostgresRepositoryTest;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Timeout;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@Import({IdempotencyService.class, IdempotencyServiceTest.Config.class})
@Transactional(propagation = Propagation.NOT_SUPPORTED)
class IdempotencyServiceTest extends PostgresRepositoryTest {

    @TestConfiguration
    static class Config {
        @Bean ObjectMapper objectMapper() { return new ObjectMapper(); }
    }

    @Autowired IdempotencyService service;
    @Autowired JdbcTemplate jdbc;
    private final AtomicInteger runs = new AtomicInteger();
    private String scope;
    private static final String KEY = "payment-key-1";

    record Result(String id, String status) {}

    @BeforeEach
    void setup() {
        scope = "payment:" + UUID.randomUUID();
    }

    private IdempotencyService.Outcome<Result> pay(String fingerprint) {
        return service.execute(scope, KEY, fingerprint, Result.class,
                () -> new Result("pay-" + runs.incrementAndGet(), "SUCCESS"));
    }

    @Test
    void replaysAndRejectsDifferentFingerprint() {
        var first = pay("booking-1:CARD");
        var second = pay("booking-1:CARD");
        assertThat(first.replayed()).isFalse();
        assertThat(second.replayed()).isTrue();
        assertThat(second.result()).isEqualTo(first.result());
        assertThatThrownBy(() -> pay("booking-2:CARD")).isInstanceOf(BusinessException.class);
        assertThat(runs.get()).isEqualTo(1);
    }

    @Test
    void keysAreScopedToCaller() {
        pay("booking-1:CARD");
        scope = "payment:" + UUID.randomUUID();
        assertThat(pay("booking-1:CARD").replayed()).isFalse();
        assertThat(runs.get()).isEqualTo(2);
    }

    @Test
    void invalidKeyIsRejected() {
        assertThatThrownBy(() -> service.execute(scope, "short", "booking-1:CARD", Result.class,
                () -> new Result("never", "SUCCESS"))).isInstanceOf(BusinessException.class);
    }

    @Test
    void failureRollsBackClaimAndBusinessWrite() {
        assertThatThrownBy(() -> service.execute(scope, KEY, "booking-1:CARD", Result.class, () -> {
            jdbc.update("""
                    insert into courtly.payment_idempotency (scope, request_key, fingerprint, expires_at)
                    values (?, 'side-effect', 'test', clock_timestamp() + interval '1 hour')
                    """, scope);
            throw new IllegalStateException("simulated transaction failure");
        })).isInstanceOf(IllegalStateException.class);
        assertThat(jdbc.queryForObject("select count(*) from courtly.payment_idempotency where scope = ?",
                Long.class, scope)).isZero();
        assertThat(pay("booking-1:CARD").replayed()).isFalse();
    }

    @Test
    void expiredEntriesCanBeReusedAndCleaned() {
        pay("booking-1:CARD");
        jdbc.update("update courtly.payment_idempotency set expires_at = now() - interval '1 hour' where scope = ?", scope);
        assertThat(pay("booking-2:CARD").replayed()).isFalse();
        jdbc.update("update courtly.payment_idempotency set expires_at = now() - interval '1 hour' where scope = ?", scope);
        service.deleteExpired();
        assertThat(jdbc.queryForObject("select count(*) from courtly.payment_idempotency where scope = ?",
                Long.class, scope)).isZero();
    }

    @Test
    @Timeout(30)
    void concurrentDuplicateWaitsAndReplaysCommittedResult() throws Exception {
        var entered = new CountDownLatch(1);
        var release = new CountDownLatch(1);
        try (var workers = Executors.newFixedThreadPool(2)) {
            var first = workers.submit(() -> service.execute(scope, KEY, "booking-1:CARD", Result.class, () -> {
                runs.incrementAndGet();
                entered.countDown();
                try {
                    if (!release.await(10, TimeUnit.SECONDS)) throw new IllegalStateException("test timed out");
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new IllegalStateException(e);
                }
                return new Result("first", "SUCCESS");
            }));
            try {
                assertThat(entered.await(10, TimeUnit.SECONDS)).isTrue();
                var second = workers.submit(() -> pay("booking-1:CARD"));
                release.countDown();
                assertThat(first.get(10, TimeUnit.SECONDS).replayed()).isFalse();
                var replay = second.get(10, TimeUnit.SECONDS);
                assertThat(replay.replayed()).isTrue();
                assertThat(replay.result().id()).isEqualTo("first");
                assertThat(runs.get()).isEqualTo(1);
            } finally {
                release.countDown();
            }
        }
    }
}
