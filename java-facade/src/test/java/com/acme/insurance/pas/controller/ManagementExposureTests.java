package com.acme.insurance.pas.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Only /manage/health is reachable; actuator admin endpoints and the H2 console are not. */
@SpringBootTest
@AutoConfigureMockMvc
public class ManagementExposureTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    public void actuatorAdminEndpoints_notExposed() throws Exception {
        for (String path : new String[]{"/manage/env", "/manage/beans", "/manage/info",
                "/manage/metrics", "/manage/mappings", "/actuator", "/actuator/health"}) {
            mockMvc.perform(get(path)).andExpect(status().isNotFound());
        }
    }

    @Test
    public void h2Console_notEnabledOutsideLocalProfile() throws Exception {
        mockMvc.perform(get("/h2-console")).andExpect(status().isNotFound());
    }
}
