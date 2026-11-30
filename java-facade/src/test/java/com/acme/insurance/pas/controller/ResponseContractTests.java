package com.acme.insurance.pas.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Characterization tests pinning the JSON wire format consumers rely on
 * (date formats, numeric types, empty 404 bodies, legacy health layout).
 */
@ActiveProfiles("test")
@SpringBootTest
@AutoConfigureMockMvc
public class ResponseContractTests {

    @Autowired
    private MockMvc mockMvc;

    @Test
    public void policy_wireFormat() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000002"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.*", hasSize(19)))
                .andExpect(jsonPath("$.policyNumber", is("POL-00000002")))
                .andExpect(jsonPath("$.policyType", is("AUT")))
                .andExpect(jsonPath("$.effectiveDate", is("2025-03-15")))
                .andExpect(jsonPath("$.expiryDate", is("2026-03-15")))
                .andExpect(jsonPath("$.inceptionDate", is("2023-03-15")))
                .andExpect(jsonPath("$.lastUpdated", isA(Number.class)))
                .andExpect(jsonPath("$.totalPremium", is(890.5)))
                .andExpect(jsonPath("$.deductible", is(500.0)))
                .andExpect(jsonPath("$.coverageLimit", is(100000.0)))
                .andExpect(jsonPath("$.renewalCount", is(2)))
                .andExpect(jsonPath("$.riskScore", is(42)))
                .andExpect(jsonPath("$.agentCode", is("AG2005")))
                .andExpect(jsonPath("$.branchCode", is("CHI1")))
                .andExpect(jsonPath("$.policyholderId", is("C000000002")))
                .andExpect(jsonPath("$.uwStatus", is("AP")))
                .andExpect(jsonPath("$.webIndicator", is("N")))
                .andExpect(jsonPath("$.apiFlag", is("Y")))
                .andExpect(jsonPath("$.updatedBy", is("TNGUYEN")));
    }

    @Test
    public void coverages_wireFormat() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000001/coverages"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/json;charset=UTF-8"))
                .andExpect(jsonPath("$[0].*", hasSize(13)))
                .andExpect(jsonPath("$[0].policyNumber", is("POL-00000001")))
                .andExpect(jsonPath("$[0].sequenceNum", is(1)))
                .andExpect(jsonPath("$[0].description", is("Dwelling Coverage")))
                .andExpect(jsonPath("$[0].coverageLimit", is(400000.0)))
                .andExpect(jsonPath("$[0].premium", is(850.0)))
                .andExpect(jsonPath("$[0].effectiveDate", is("2025-01-01")))
                .andExpect(jsonPath("$[0].expiryDate", is("2026-01-01")))
                .andExpect(jsonPath("$[0].coinsurancePct", is(80)))
                .andExpect(jsonPath("$[0].ratingTerritory", is("IL0627")))
                .andExpect(jsonPath("$[0].classCode", is("R1001")));
    }

    @Test
    public void missingPolicy_returnsEmpty404() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-99999999"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/v1/policies/POL-99999999/coverages"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    public void trailingSlash_stillMatches() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000001/"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyNumber", is("POL-00000001")));
    }

    @Test
    public void jsonSuffix_stillMatches() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000001.json"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.policyNumber", is("POL-00000001")));
        mockMvc.perform(get("/api/v1/policies/POL-00000001/coverages.json"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].policyNumber", is("POL-00000001")));
        mockMvc.perform(get("/api/v1/policies/POL-99999999.json"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
        mockMvc.perform(get("/api/v1/policies/POL-00000001.JSON").header("Accept", "text/html"))
                .andExpect(status().isOk())
                .andExpect(header().string("Content-Type", "application/json;charset=UTF-8"))
                .andExpect(jsonPath("$.policyNumber", is("POL-00000001")));
        mockMvc.perform(get("/manage/health.JSON"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get("/manage/health.json"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/vnd.spring-boot.actuator.v1+json"))
                .andExpect(jsonPath("$.db.hello", is(1)));
    }

    @Test
    public void health_legacyLayout() throws Exception {
        mockMvc.perform(get("/manage/health"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/vnd.spring-boot.actuator.v1+json"))
                .andExpect(jsonPath("$.*", hasSize(3)))
                .andExpect(jsonPath("$.status", is("UP")))
                .andExpect(jsonPath("$.diskSpace.*", hasSize(4)))
                .andExpect(jsonPath("$.diskSpace.status", is("UP")))
                .andExpect(jsonPath("$.diskSpace.total", isA(Number.class)))
                .andExpect(jsonPath("$.diskSpace.free", isA(Number.class)))
                .andExpect(jsonPath("$.diskSpace.threshold", is(10485760)))
                .andExpect(jsonPath("$.db.*", hasSize(3)))
                .andExpect(jsonPath("$.db.status", is("UP")))
                .andExpect(jsonPath("$.db.database", is("H2")))
                .andExpect(jsonPath("$.db.hello", is(1)));
    }

}
