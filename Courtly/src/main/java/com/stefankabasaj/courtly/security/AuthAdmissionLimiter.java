package com.stefankabasaj.courtly.security;

import com.stefankabasaj.courtly.exception.TooManyRequestsException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;

/** Counts every validated public authentication request before expensive password work. */
@Component
public class AuthAdmissionLimiter {
    private static final Duration WINDOW = Duration.ofMinutes(1);
    private final FailureCounter counter;
    private final int registrations;
    private final int logins;

    public AuthAdmissionLimiter(FailureCounter counter,
            @Value("${app.security.admission.registrations-per-minute:10}") int registrations,
            @Value("${app.security.admission.logins-per-minute:60}") int logins) {
        if (registrations < 1 || logins < 1) {
            throw new IllegalArgumentException("Authentication admission limits must be positive");
        }
        this.counter = counter;
        this.registrations = registrations;
        this.logins = logins;
    }

    public void registration(String ip) {
        admit("admission:register:" + ip, registrations);
    }

    public void login(String ip) {
        admit("admission:login:" + ip, logins);
    }

    private void admit(String key, int limit) {
        long attempts = counter.increment(key, WINDOW);
        if (attempts > limit) {
            Duration remaining = counter.timeLeft(key);
            long seconds = Math.max(1, remaining.toSeconds() + (remaining.toNanosPart() == 0 ? 0 : 1));
            throw new TooManyRequestsException("Too many authentication requests. Please try again shortly.", seconds);
        }
    }
}
