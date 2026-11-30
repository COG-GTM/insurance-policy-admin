package com.acme.insurance.pas.health;

import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.boot.actuate.health.HttpCodeStatusMapper;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.actuate.health.StatusAggregator;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Set;

/**
 * GET /manage/health in the Spring Boot 1.x layout monitoring relies on:
 * {"status":"UP","diskSpace":{"status":"UP",...},"db":{"status":"UP",...}}.
 * Actuator's own web endpoints stay disabled (see application.properties).
 */
@RestController
public class LegacyHealthController {

    static final String ACTUATOR_V1_JSON = "application/vnd.spring-boot.actuator.v1+json";
    private static final String SUFFIX = "HealthIndicator";

    private final Map<String, HealthIndicator> indicators;

    public LegacyHealthController(Map<String, HealthIndicator> indicators) {
        // Like Boot 1.x, report the application itself as UP when no other check is enabled.
        this.indicators = indicators.isEmpty()
                ? Map.of("applicationHealthIndicator", () -> Health.up().build())
                : indicators;
    }

    @GetMapping(path = "/manage/health", produces = {ACTUATOR_V1_JSON, MediaType.APPLICATION_JSON_VALUE})
    public ResponseEntity<Map<String, Object>> health() {
        Map<String, Object> components = new LinkedHashMap<>();
        Set<Status> statuses = new LinkedHashSet<>();
        indicators.forEach((beanName, indicator) -> {
            Health health = indicator.health();
            statuses.add(health.getStatus());
            Map<String, Object> component = new LinkedHashMap<>();
            component.put("status", health.getStatus().getCode());
            component.putAll(health.getDetails());
            components.put(componentName(beanName), component);
        });
        Status status = StatusAggregator.getDefault().getAggregateStatus(statuses);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("status", status.getCode());
        body.putAll(components);
        return ResponseEntity.status(HttpCodeStatusMapper.DEFAULT.getStatusCode(status)).body(body);
    }

    private static String componentName(String beanName) {
        return beanName.endsWith(SUFFIX) && beanName.length() > SUFFIX.length()
                ? beanName.substring(0, beanName.length() - SUFFIX.length())
                : beanName;
    }
}
