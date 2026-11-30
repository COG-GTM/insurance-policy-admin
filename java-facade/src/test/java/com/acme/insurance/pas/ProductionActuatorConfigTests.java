package com.acme.insurance.pas;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.is;
import static org.junit.Assert.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Loads the production application.properties (shadowed on the test classpath)
 * with only the datasource swapped for H2, and checks the management surface.
 */
@RunWith(SpringRunner.class)
@SpringBootTest
@AutoConfigureMockMvc
@TestPropertySource(
        locations = "file:src/main/resources/application.properties",
        properties = {
                "spring.datasource.url=jdbc:h2:mem:prodcfg;DB_CLOSE_DELAY=-1;MODE=DB2",
                "spring.datasource.username=sa",
                "spring.datasource.password=",
                "spring.datasource.driver-class-name=org.h2.Driver",
                "spring.datasource.initialize=true",
                "logging.file=target/production-actuator-config-test.log"
        })
public class ProductionActuatorConfigTests {

    private static final String[] SENSITIVE_ENDPOINTS = {
            "heapdump", "env", "trace", "logfile", "loggers", "dump",
            "mappings", "beans", "configprops", "metrics", "autoconfig", "info", "auditevents"
    };

    @Autowired
    private MockMvc mockMvc;

    @Test
    public void sensitiveManagementEndpointsAreNotExposed() throws Exception {
        List<String> exposed = new ArrayList<>();
        for (String endpoint : SENSITIVE_ENDPOINTS) {
            int status = mockMvc.perform(get("/manage/" + endpoint)).andReturn().getResponse().getStatus();
            if (status != 404) {
                exposed.add(endpoint + "=" + status);
            }
        }
        assertTrue("Exposed management endpoints: " + exposed, exposed.isEmpty());
    }

    @Test
    public void loggersCannotBeChanged() throws Exception {
        mockMvc.perform(post("/manage/loggers/org.springframework.jdbc")
                        .contentType("application/json")
                        .content("{\"configuredLevel\":\"TRACE\"}"))
                .andExpect(status().isNotFound());
    }

    @Test
    public void healthRemainsAvailable() throws Exception {
        mockMvc.perform(get("/manage/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status", is("UP")));
    }

    @Test
    public void policyApiStillWorks() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000001"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/policies/POL-00000001/coverages"))
                .andExpect(status().isOk());
    }
}
