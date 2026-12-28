package com.acme.insurance.pas.controller;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static org.hamcrest.Matchers.*;

@RunWith(SpringRunner.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class PolicyControllerEdgeCaseTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private void insertPolicy(String policyNumber) {
        jdbcTemplate.update(
                "INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, " +
                "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID) " +
                "VALUES (?, 'HOM', '2025-07-01', '2026-07-01', 'C000000001')",
                policyNumber);
    }

    @Test
    public void getPolicy_serializesDatesAndAmounts() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000003"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyType", is("CGL")))
                .andExpect(jsonPath("$.effectiveDate", is("2025-06-01")))
                .andExpect(jsonPath("$.expiryDate", is("2026-06-01")))
                .andExpect(jsonPath("$.inceptionDate", is("2022-06-01")))
                .andExpect(jsonPath("$.coverageLimit", is(2000000.0)))
                .andExpect(jsonPath("$.renewalCount", is(3)))
                .andExpect(jsonPath("$.riskScore", is(55)))
                .andExpect(jsonPath("$.lastUpdated", isA(Number.class)));
    }

    @Test
    public void getPolicy_nullOptionalFieldsAreReturnedAsNull() throws Exception {
        insertPolicy("POL-TEST0101");

        mockMvc.perform(get("/api/v1/policies/POL-TEST0101"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyNumber", is("POL-TEST0101")))
                .andExpect(jsonPath("$.policyStatus", is("PN")))
                .andExpect(jsonPath("$.updatedBy", is("SYSTEM")))
                .andExpect(jsonPath("$.agentCode").value(nullValue()))
                .andExpect(jsonPath("$.branchCode").value(nullValue()))
                .andExpect(jsonPath("$.inceptionDate").value(nullValue()));
    }

    @Test
    public void getCoverages_existingPolicyWithoutCoverages_returnsEmptyArray() throws Exception {
        insertPolicy("POL-TEST0102");

        mockMvc.perform(get("/api/v1/policies/POL-TEST0102/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    public void getCoverages_returnsOnlyRequestedPolicyInSequenceOrder() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000003/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[*].policyNumber", everyItem(is("POL-00000003"))))
                .andExpect(jsonPath("$[0].sequenceNum", is(1)))
                .andExpect(jsonPath("$[0].coverageType", is("PREM")))
                .andExpect(jsonPath("$[0].premium", is(2800.0)))
                .andExpect(jsonPath("$[1].sequenceNum", is(2)))
                .andExpect(jsonPath("$[1].coverageType", is("PROD")))
                .andExpect(jsonPath("$[1].ratingTerritory", is("MI0482")));
    }

    @Test
    public void getPolicy_lookupIsCaseSensitive() throws Exception {
        mockMvc.perform(get("/api/v1/policies/pol-00000001"))
                .andExpect(status().isNotFound());
    }

    @Test
    public void policies_areReadOnly() throws Exception {
        mockMvc.perform(post("/api/v1/policies/POL-00000001"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(delete("/api/v1/policies/POL-00000001"))
                .andExpect(status().isMethodNotAllowed());
        mockMvc.perform(get("/api/v1/policies/POL-00000001"))
                .andExpect(status().isOk());
    }
}
