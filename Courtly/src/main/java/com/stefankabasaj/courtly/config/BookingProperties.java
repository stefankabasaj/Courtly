package com.stefankabasaj.courtly.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;

// app.booking.* - how long a PENDING booking holds its slot before it has to be paid
@ConfigurationProperties(prefix = "app.booking")
public record BookingProperties(@DefaultValue("15m") Duration paymentTimeout) {

    public BookingProperties {
        if (paymentTimeout == null || paymentTimeout.isZero() || paymentTimeout.isNegative()) {
            throw new IllegalArgumentException("Payment timeout must be positive");
        }
    }

    // Use one deadline calculation for API responses, notifications and payment checks.
    public Instant payBy(Instant createdAt) {
        return createdAt.plus(paymentTimeout);
    }

    public LocalDateTime localPayBy(Instant createdAt) {
        return payBy(createdAt).atZone(ZoneId.systemDefault()).toLocalDateTime();
    }
}
