package com.acme.insurance.premiumbatch;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

@TestConfiguration
class FixedClockConfig {

    static final Instant RUN_INSTANT = Instant.parse("2026-11-30T19:00:00Z");

    @Bean
    @Primary
    Clock fixedClock() {
        return Clock.fixed(RUN_INSTANT, ZoneOffset.UTC);
    }
}
