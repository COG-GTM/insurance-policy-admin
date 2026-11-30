package com.acme.insurance.premiumbatch;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.annotation.Bean;

@SpringBootApplication
public class PremiumBatchApplication {

    public static void main(String[] args) {
        SpringApplication.run(PremiumBatchApplication.class, args);
    }

    /** Business clock (WS-CURRENT-DATE source); fixed when premium-batch.fixed-instant is set. */
    @Bean
    Clock businessClock(@Value("${premium-batch.fixed-instant:}") String fixedInstant) {
        if (fixedInstant == null || fixedInstant.isBlank()) {
            return Clock.systemDefaultZone();
        }
        return Clock.fixed(Instant.parse(fixedInstant.trim()), ZoneOffset.UTC);
    }
}
