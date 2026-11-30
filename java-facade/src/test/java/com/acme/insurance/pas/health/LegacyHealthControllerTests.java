package com.acme.insurance.pas.health;

import org.junit.jupiter.api.Test;
import org.springframework.http.ResponseEntity;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

public class LegacyHealthControllerTests {

    @Test
    public void noChecksEnabled_reportsApplicationUp() {
        ResponseEntity<Map<String, Object>> response = new LegacyHealthController(Map.of()).health();
        assertThat(response.getStatusCode().value()).isEqualTo(200);
        assertThat(response.getBody()).isEqualTo(Map.of("status", "UP", "application", Map.of("status", "UP")));
    }
}
