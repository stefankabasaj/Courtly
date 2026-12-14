package com.stefankabasaj.courtly.security;

import com.stefankabasaj.courtly.exception.TooManyRequestsException;
import org.junit.jupiter.api.Test;
import java.time.Duration;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.*;

class AuthAdmissionLimiterTest {
    private final FailureCounter counter = mock(FailureCounter.class);
    private final AuthAdmissionLimiter limiter = new AuthAdmissionLimiter(counter, 2, 5);

    @Test
    void registrationUsesAtomicIncrementAndReturnsRemainingWindow() {
        String key = "admission:register:192.0.2.1";
        when(counter.increment(key, Duration.ofMinutes(1))).thenReturn(1L, 2L, 3L);
        when(counter.timeLeft(key)).thenReturn(Duration.ofMillis(1501));
        limiter.registration("192.0.2.1");
        limiter.registration("192.0.2.1");
        assertThatThrownBy(() -> limiter.registration("192.0.2.1"))
                .isInstanceOfSatisfying(TooManyRequestsException.class,
                        ex -> assertThat(ex.getRetryAfterSeconds()).isEqualTo(2));
    }

    @Test
    void loginAndRegistrationUseSeparateKeys() {
        when(counter.increment("admission:login:192.0.2.1", Duration.ofMinutes(1))).thenReturn(5L);
        limiter.login("192.0.2.1");
        verify(counter).increment("admission:login:192.0.2.1", Duration.ofMinutes(1));
        verifyNoMoreInteractions(counter);
    }
}
