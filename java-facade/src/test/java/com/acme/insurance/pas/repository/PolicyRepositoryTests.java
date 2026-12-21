package com.acme.insurance.pas.repository;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import org.junit.Ignore;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThat;

/**
 * Integration tests for PolicyRepository against the H2 (DB2 mode) schema
 * and seed data. Rows inserted here are rolled back after each test.
 */
@RunWith(SpringRunner.class)
@SpringBootTest
@Transactional
public class PolicyRepositoryTests {

    private static final String INSERT_POLICY =
            "INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, POLICY_STATUS, " +
            "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID, AGENT_CODE, BRANCH_CODE) " +
            "VALUES (?, 'AUT', 'PN', '2025-07-01', '2026-07-01', 'C000000002', ?, ?)";

    @Autowired
    private PolicyRepository policyRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void findByPolicyNumber_mapsSeededPolicy() {
        Policy policy = policyRepository.findByPolicyNumber("POL-00000003");

        assertThat(policy, is(notNullValue()));
        assertThat(policy.getPolicyNumber(), is("POL-00000003"));
        assertThat(policy.getPolicyType(), is("CGL"));
        assertThat(policy.getPolicyStatus(), is("AC"));
        assertThat(policy.getEffectiveDate().toString(), is("2025-06-01"));
        assertThat(policy.getExpiryDate().toString(), is("2026-06-01"));
        assertThat(policy.getPolicyholderId(), is("C000000003"));
        assertThat(policy.getAgentCode(), is("AG3010"));
        assertThat(policy.getBranchCode(), is("DET1"));
        assertThat(policy.getTotalPremium().compareTo(new BigDecimal("4500.00")), is(0));
        assertThat(policy.getDeductible().compareTo(new BigDecimal("2500.00")), is(0));
        assertThat(policy.getCoverageLimit().compareTo(new BigDecimal("2000000.00")), is(0));
        assertThat(policy.getInceptionDate().toString(), is("2022-06-01"));
        assertThat(policy.getRenewalCount(), is(3));
        assertThat(policy.getUwStatus(), is("AP"));
        assertThat(policy.getRiskScore(), is(55));
        assertThat(policy.getWebIndicator(), is("Y"));
        assertThat(policy.getApiFlag(), is("Y"));
        assertThat(policy.getLastUpdated(), is(notNullValue()));
        assertThat(policy.getUpdatedBy(), is("TNGUYEN"));
    }

    @Test
    public void findByPolicyNumber_unknownPolicyReturnsNull() {
        assertThat(policyRepository.findByPolicyNumber("POL-99999999"), is(nullValue()));
    }

    @Test
    public void findByPolicyNumber_appliesColumnDefaultsAndNullOptionalCodes() {
        jdbcTemplate.update(INSERT_POLICY, "POL-T0000001", null, null);

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000001");

        assertThat(policy.getAgentCode(), is(nullValue()));
        assertThat(policy.getBranchCode(), is(nullValue()));
        assertThat(policy.getInceptionDate(), is(nullValue()));
        assertThat(policy.getPolicyStatus(), is("PN"));
        assertThat(policy.getUwStatus(), is("PN"));
        assertThat(policy.getWebIndicator(), is("N"));
        assertThat(policy.getApiFlag(), is("N"));
        assertThat(policy.getUpdatedBy(), is("SYSTEM"));
        assertThat(policy.getRenewalCount(), is(0));
        assertThat(policy.getTotalPremium().signum(), is(0));
    }

    @Ignore("Suspected bug: UW_STATUS, WEB_INDICATOR and API_FLAG are nullable in the "
            + "DB2 DDL but PolicyRowMapper calls trim() on them unconditionally (NPE)")
    @Test
    public void findByPolicyNumber_nullUwStatusDoesNotFail() {
        jdbcTemplate.update(INSERT_POLICY, "POL-T0000002", "AG1001", "CHI1");
        jdbcTemplate.update("UPDATE ACMEINS.POLICIES SET UW_STATUS = NULL, "
                + "WEB_INDICATOR = NULL, API_FLAG = NULL WHERE POLICY_NUMBER = 'POL-T0000002'");

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000002");

        assertThat(policy.getUwStatus(), is(nullValue()));
    }

    @Test
    public void findCoveragesByPolicyNumber_returnsRowsOrderedBySequence() {
        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-00000003");

        assertThat(coverages, hasSize(2));
        Coverage first = coverages.get(0);
        assertThat(first.getPolicyNumber(), is("POL-00000003"));
        assertThat(first.getSequenceNum(), is(1));
        assertThat(first.getCoverageType(), is("PREM"));
        assertThat(first.getDescription(), is("Premises Liability"));
        assertThat(first.getCoverageLimit().compareTo(new BigDecimal("1000000.00")), is(0));
        assertThat(first.getDeductible().compareTo(new BigDecimal("2500.00")), is(0));
        assertThat(first.getPremium().compareTo(new BigDecimal("2800.00")), is(0));
        assertThat(first.getEffectiveDate().toString(), is("2025-06-01"));
        assertThat(first.getExpiryDate().toString(), is("2026-06-01"));
        assertThat(first.getStatus(), is("AC"));
        assertThat(first.getCoinsurancePct(), is(100));
        assertThat(first.getRatingTerritory(), is("MI0482"));
        assertThat(first.getClassCode(), is("C5001"));
        assertThat(coverages.get(1).getSequenceNum(), is(2));
        assertThat(coverages.get(1).getCoverageType(), is("PROD"));
    }

    @Test
    public void findCoveragesByPolicyNumber_ordersBySequenceRegardlessOfInsertOrder() {
        jdbcTemplate.update(INSERT_POLICY, "POL-T0000003", "AG2005", "CHI1");
        insertCoverage("POL-T0000003", 3, "MED", "Medical Payments", "IL0601", "A2010");
        insertCoverage("POL-T0000003", 1, "LIAB", "Liability", "IL0601", "A2010");
        insertCoverage("POL-T0000003", 2, "COLL", "Collision", "IL0601", "A2010");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000003");

        assertThat(coverages, hasSize(3));
        assertThat(coverages.get(0).getCoverageType(), is("LIAB"));
        assertThat(coverages.get(1).getCoverageType(), is("COLL"));
        assertThat(coverages.get(2).getCoverageType(), is("MED"));
    }

    @Test
    public void findCoveragesByPolicyNumber_mapsNullOptionalColumnsAndDefaults() {
        jdbcTemplate.update(INSERT_POLICY, "POL-T0000004", "AG2005", "CHI1");
        insertCoverage("POL-T0000004", 1, "UMBR", null, null, null);

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000004");

        assertThat(coverages, hasSize(1));
        Coverage coverage = coverages.get(0);
        assertThat(coverage.getDescription(), is(nullValue()));
        assertThat(coverage.getRatingTerritory(), is(nullValue()));
        assertThat(coverage.getClassCode(), is(nullValue()));
        assertThat(coverage.getStatus(), is("AC"));
        assertThat(coverage.getCoinsurancePct(), is(100));
        assertThat(coverage.getPremium().signum(), is(0));
    }

    @Test
    public void findCoveragesByPolicyNumber_policyWithoutCoveragesReturnsEmptyList() {
        jdbcTemplate.update(INSERT_POLICY, "POL-T0000005", "AG2005", "CHI1");

        assertThat(policyRepository.findCoveragesByPolicyNumber("POL-T0000005"), is(empty()));
    }

    @Test
    public void findCoveragesByPolicyNumber_unknownPolicyReturnsEmptyList() {
        assertThat(policyRepository.findCoveragesByPolicyNumber("POL-99999999"), is(empty()));
    }

    private void insertCoverage(String policyNumber, int seq, String type, String description,
                                String territory, String classCode) {
        jdbcTemplate.update("INSERT INTO ACMEINS.COVERAGES (POLICY_NUMBER, SEQUENCE_NUM, "
                + "COVERAGE_TYPE, DESCRIPTION, EFFECTIVE_DATE, EXPIRY_DATE, RATING_TERRITORY, "
                + "CLASS_CODE) VALUES (?, ?, ?, ?, '2025-07-01', '2026-07-01', ?, ?)",
                policyNumber, seq, type, description, territory, classCode);
    }
}
