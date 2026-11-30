package com.acme.insurance.pas.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.boot.test.web.client.TestRestTemplate;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Only /manage/health is reachable; actuator admin endpoints and the H2 console are not.
 * Uses a real server so separately registered servlets (H2 console) are covered too.
 */
@ActiveProfiles("test")
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
public class ManagementExposureTests {

    @Autowired
    private TestRestTemplate rest;

    @Test
    public void actuatorAdminEndpoints_notExposed() {
        for (String path : new String[]{"/manage/env", "/manage/beans", "/manage/info",
                "/manage/metrics", "/manage/mappings", "/actuator", "/actuator/health"}) {
            assertThat(rest.getForEntity(path, String.class).getStatusCode().value()).as(path).isEqualTo(404);
        }
    }

    @Test
    public void h2Console_notEnabledOutsideLocalProfile() {
        assertThat(rest.getForEntity("/h2-console/", String.class).getStatusCode().value()).isEqualTo(404);
    }
}
