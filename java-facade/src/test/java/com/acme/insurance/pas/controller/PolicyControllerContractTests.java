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

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * End-to-end JSON contract checks (H2 seed data) for the fields and formats
 * consumers rely on, complementing compat/api/snapshots.
 */
@RunWith(SpringRunner.class)
@SpringBootTest
@AutoConfigureMockMvc
@Transactional
public class PolicyControllerContractTests {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void getPolicy_serializesAllFieldsWithDateAndNumberFormats() throws Exception {
        long lastUpdatedMillis = jdbcTemplate.queryForObject(
                "SELECT LAST_UPDATED FROM ACMEINS.POLICIES WHERE POLICY_NUMBER = 'POL-00000002'",
                java.sql.Timestamp.class).getTime();

        mockMvc.perform(get("/api/v1/policies/POL-00000002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyNumber", is("POL-00000002")))
                .andExpect(jsonPath("$.policyType", is("AUT")))
                .andExpect(jsonPath("$.policyStatus", is("AC")))
                .andExpect(jsonPath("$.effectiveDate", is("2025-03-15")))
                .andExpect(jsonPath("$.expiryDate", is("2026-03-15")))
                .andExpect(jsonPath("$.inceptionDate", is("2023-03-15")))
                .andExpect(jsonPath("$.policyholderId", is("C000000002")))
                .andExpect(jsonPath("$.agentCode", is("AG2005")))
                .andExpect(jsonPath("$.branchCode", is("CHI1")))
                .andExpect(jsonPath("$.totalPremium", is(890.5)))
                .andExpect(jsonPath("$.deductible", is(500.0)))
                .andExpect(jsonPath("$.coverageLimit", is(100000.0)))
                .andExpect(jsonPath("$.renewalCount", is(2)))
                .andExpect(jsonPath("$.uwStatus", is("AP")))
                .andExpect(jsonPath("$.riskScore", is(42)))
                .andExpect(jsonPath("$.webIndicator", is("N")))
                .andExpect(jsonPath("$.apiFlag", is("Y")))
                .andExpect(jsonPath("$.lastUpdated", is(lastUpdatedMillis)))
                .andExpect(jsonPath("$.updatedBy", is("TNGUYEN")));
    }

    @Test
    public void getPolicy_nullOptionalCodesAreSerializedAsNull() throws Exception {
        jdbcTemplate.update("INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, "
                + "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID) "
                + "VALUES ('POL-T0000010', 'HOM', '2025-08-01', '2026-08-01', 'C000000001')");

        mockMvc.perform(get("/api/v1/policies/POL-T0000010"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyNumber", is("POL-T0000010")))
                .andExpect(jsonPath("$.agentCode", is(nullValue())))
                .andExpect(jsonPath("$.branchCode", is(nullValue())))
                .andExpect(jsonPath("$.inceptionDate", is(nullValue())))
                .andExpect(jsonPath("$.policyStatus", is("PN")));
    }

    @Test
    public void getCoverages_existingPolicyWithoutCoveragesReturnsEmptyArray() throws Exception {
        jdbcTemplate.update("INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, "
                + "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID) "
                + "VALUES ('POL-T0000011', 'HOM', '2025-08-01', '2026-08-01', 'C000000001')");

        mockMvc.perform(get("/api/v1/policies/POL-T0000011/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    public void getCoverages_serializesCoverageFields() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-00000002/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].policyNumber", is("POL-00000002")))
                .andExpect(jsonPath("$[0].sequenceNum", is(1)))
                .andExpect(jsonPath("$[0].coverageType", is("LIAB")))
                .andExpect(jsonPath("$[0].description", is("Liability")))
                .andExpect(jsonPath("$[0].coverageLimit", is(50000.0)))
                .andExpect(jsonPath("$[0].deductible", is(0.0)))
                .andExpect(jsonPath("$[0].premium", is(450.5)))
                .andExpect(jsonPath("$[0].effectiveDate", is("2025-03-15")))
                .andExpect(jsonPath("$[0].expiryDate", is("2026-03-15")))
                .andExpect(jsonPath("$[0].status", is("AC")))
                .andExpect(jsonPath("$[0].coinsurancePct", is(100)))
                .andExpect(jsonPath("$[0].ratingTerritory", is("IL0601")))
                .andExpect(jsonPath("$[0].classCode", is("A2010")))
                .andExpect(jsonPath("$[1].coverageType", is("COLL")));
    }
}
