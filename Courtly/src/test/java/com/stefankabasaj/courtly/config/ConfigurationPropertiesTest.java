package com.stefankabasaj.courtly.config;

import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.time.Instant;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ConfigurationPropertiesTest {

    @Test
    void rejectsNonPositiveBookingTimeout() {
        assertThatThrownBy(() -> new BookingProperties(Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new BookingProperties(Duration.ofSeconds(-1)))
                .isInstanceOf(IllegalArgumentException.class);
        Instant created = Instant.parse("2026-01-01T10:00:00Z");
        assertThat(new BookingProperties(Duration.ofMinutes(15)).payBy(created))
                .isEqualTo(created.plusSeconds(900));
    }

    @Test
    void rejectsInvalidLoginLimitsAndUnusableRedisExpiry() {
        assertThatThrownBy(() -> new LoginRateLimitProperties(0, 20, Duration.ofMinutes(15)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginRateLimitProperties(5, 0, Duration.ofMinutes(15)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginRateLimitProperties(5, 20, Duration.ZERO))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new LoginRateLimitProperties(5, 20, Duration.ofNanos(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
