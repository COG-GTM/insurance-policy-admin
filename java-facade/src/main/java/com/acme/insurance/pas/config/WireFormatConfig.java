package com.acme.insurance.pas.config;

import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.ser.std.SqlDateSerializer;
import org.springframework.boot.autoconfigure.jackson.Jackson2ObjectMapperBuilderCustomizer;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.filter.UrlHandlerFilter;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.util.Collections;
import java.util.Enumeration;
import java.util.List;
import java.util.regex.Pattern;

/**
 * Keeps the JSON wire format and URL matching that consumers saw on the
 * Spring Boot 1.5 / Jackson 2.8 build:
 * DATE columns as "yyyy-MM-dd", TIMESTAMP columns as epoch millis, and
 * request paths with a trailing slash or a ".json" suffix still matching
 * (Spring MVC 4 suffix pattern matching was removed in Spring 6).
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

    @Bean
    @Order(Ordered.HIGHEST_PRECEDENCE + 100)
    public OncePerRequestFilter jsonSuffixFilter() {
        return new JsonSuffixFilter();
    }

    /**
     * Serves "/api/v1/policies/{n}.json" and ".../coverages.json" (any case, JSON even when
     * Accept asks for something else) and "/manage/health.json", as Spring MVC 4 did.
     */
    static final class JsonSuffixFilter extends OncePerRequestFilter {

        private static final int SUFFIX_LENGTH = ".json".length();
        private static final Pattern API_PATHS = Pattern.compile("/api/v1/policies/[^/]+(/coverages)?(?i:\\.json)");
        private static final Pattern HEALTH_PATH = Pattern.compile("/manage/health\\.json");

        @Override
        protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
                throws ServletException, IOException {
            String path = request.getRequestURI().substring(request.getContextPath().length());
            boolean api = API_PATHS.matcher(path).matches();
            if (!api && !HEALTH_PATH.matcher(path).matches()) {
                chain.doFilter(request, response);
                return;
            }
            chain.doFilter(new HttpServletRequestWrapper(request) {
                @Override
                public String getRequestURI() {
                    return strip(super.getRequestURI());
                }

                @Override
                public StringBuffer getRequestURL() {
                    return new StringBuffer(strip(super.getRequestURL().toString()));
                }

                @Override
                public String getServletPath() {
                    return strip(super.getServletPath());
                }

                @Override
                public String getHeader(String name) {
                    return api && HttpHeaders.ACCEPT.equalsIgnoreCase(name)
                            ? MediaType.APPLICATION_JSON_VALUE : super.getHeader(name);
                }

                @Override
                public Enumeration<String> getHeaders(String name) {
                    return api && HttpHeaders.ACCEPT.equalsIgnoreCase(name)
                            ? Collections.enumeration(List.of(MediaType.APPLICATION_JSON_VALUE))
                            : super.getHeaders(name);
                }
            }, response);
        }

        private static String strip(String value) {
            return value.substring(0, value.length() - SUFFIX_LENGTH);
        }
    }
}
