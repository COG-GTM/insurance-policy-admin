package com.acme.insurance.pas.config;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.ser.std.SqlDateSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.filter.UrlHandlerFilter;

/**
 * Keeps the JSON wire format and URL matching that consumers saw on the
 * Spring Boot 1.5 / Jackson 2.8 build:
 * DATE columns as "yyyy-MM-dd", TIMESTAMP columns as epoch millis, and
 * request paths with a trailing slash still matching.
 */
@Configuration
public class WireFormatConfig {

    @Bean
    public Jackson2ObjectMapperBuilderCustomizer legacyDateFormat() {
        return builder -> builder
                .featuresToEnable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .serializerByType(java.sql.Date.class,
                        new SqlDateSerializer().withFormat(Boolean.FALSE, null));
    }

    @Bean
    public UrlHandlerFilter trailingSlashFilter() {
        return UrlHandlerFilter.trailingSlashHandler("/api/**", "/manage/**")
                .wrapRequest()
                .build();
    }
}
