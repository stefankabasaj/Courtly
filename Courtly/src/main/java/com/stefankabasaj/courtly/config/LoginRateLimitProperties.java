package com.stefankabasaj.courtly.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;

// app.security.login.* - how many failed logins are allowed before we answer 429
@ConfigurationProperties(prefix = "app.security.login")
public record LoginRateLimitProperties(
        @DefaultValue("5")   int maxFailuresPerEmail,
        @DefaultValue("20")  int maxFailuresPerIp,
        @DefaultValue("15m") Duration window
) {
    public LoginRateLimitProperties {
        if (maxFailuresPerEmail < 1 || maxFailuresPerIp < 1) {
            throw new IllegalArgumentException("Login failure limits must be positive");
        }
        if (window == null || window.compareTo(Duration.ofMillis(1)) < 0) {
            throw new IllegalArgumentException("Login rate limit window must be at least one millisecond");
        }
    }
}
