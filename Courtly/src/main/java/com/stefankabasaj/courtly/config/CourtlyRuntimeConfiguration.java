package com.stefankabasaj.courtly.config;

import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import java.time.Clock;
@Configuration
@EnableScheduling
@EnableConfigurationProperties({
        AdminProperties.class,
        BookingProperties.class,
        OpeningHoursProperties.class,
        LoginRateLimitProperties.class,
        RegistrationRateLimitProperties.class
})
public class CourtlyRuntimeConfiguration {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }
}
