package com.acme.insurance.premiumbatch;

import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/** Run date source (PREMBAT {@code ACCEPT WS-CURRENT-DATE FROM DATE}); replaceable in tests. */
@Configuration
public class ClockConfig {

    @Bean
    public Clock clock() {
        return Clock.systemDefaultZone();
    }
}
