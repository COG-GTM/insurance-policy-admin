package com.acme.insurance.pas.repository;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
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
import static org.junit.Assert.*;

@RunWith(SpringRunner.class)
@SpringBootTest
@Transactional
public class PolicyRepositoryTests {

    @Autowired
    private PolicyRepository policyRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private void insertPolicy(String policyNumber, String agentCode, String branchCode) {
        jdbcTemplate.update(
                "INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, POLICY_STATUS, " +
                "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID, AGENT_CODE, BRANCH_CODE, " +
                "UPDATED_BY) VALUES (?, 'AUT', 'PN', '2025-07-01', '2026-07-01', " +
                "'C000000002', ?, ?, 'TESTUSR')",
                policyNumber, agentCode, branchCode);
    }

    private void insertCoverage(String policyNumber, int seq, String type, String description,
                                String territory, String classCode) {
        jdbcTemplate.update(
                "INSERT INTO ACMEINS.COVERAGES (POLICY_NUMBER, SEQUENCE_NUM, COVERAGE_TYPE, " +
                "DESCRIPTION, EFFECTIVE_DATE, EXPIRY_DATE, RATING_TERRITORY, CLASS_CODE) " +
                "VALUES (?, ?, ?, ?, '2025-07-01', '2026-07-01', ?, ?)",
                policyNumber, seq, type, description, territory, classCode);
    }

    @Test
    public void findByPolicyNumber_mapsEveryColumn() {
        Policy policy = policyRepository.findByPolicyNumber("POL-00000002");

        assertEquals("POL-00000002", policy.getPolicyNumber());
        assertEquals("AUT", policy.getPolicyType());
        assertEquals("AC", policy.getPolicyStatus());
        assertEquals(Date.valueOf("2025-03-15"), policy.getEffectiveDate());
        assertEquals(Date.valueOf("2026-03-15"), policy.getExpiryDate());
        assertEquals("C000000002", policy.getPolicyholderId());
        assertEquals("AG2005", policy.getAgentCode());
        assertEquals("CHI1", policy.getBranchCode());
        assertEquals(0, new BigDecimal("890.50").compareTo(policy.getTotalPremium()));
        assertEquals(0, new BigDecimal("500.00").compareTo(policy.getDeductible()));
        assertEquals(0, new BigDecimal("100000.00").compareTo(policy.getCoverageLimit()));
        assertEquals(Date.valueOf("2023-03-15"), policy.getInceptionDate());
        assertEquals(2, policy.getRenewalCount());
        assertEquals("AP", policy.getUwStatus());
        assertEquals(42, policy.getRiskScore());
        assertEquals("N", policy.getWebIndicator());
        assertEquals("Y", policy.getApiFlag());
        assertNotNull(policy.getLastUpdated());
        assertEquals("TNGUYEN", policy.getUpdatedBy());
    }

    @Test
    public void findByPolicyNumber_unknownPolicy_returnsNull() {
        assertNull(policyRepository.findByPolicyNumber("POL-99999999"));
    }

    @Test
    public void findByPolicyNumber_isExactMatchNotPattern() {
        assertNull(policyRepository.findByPolicyNumber("POL-0000000%"));
    }

    @Test
    public void findByPolicyNumber_appliesColumnDefaultsForNewPolicy() {
        insertPolicy("POL-TEST0001", "AG7777", "DET1");

        Policy policy = policyRepository.findByPolicyNumber("POL-TEST0001");

        assertEquals("PN", policy.getPolicyStatus());
        assertEquals("PN", policy.getUwStatus());
        assertEquals("N", policy.getWebIndicator());
        assertEquals("N", policy.getApiFlag());
        assertEquals(0, BigDecimal.ZERO.compareTo(policy.getTotalPremium()));
        assertEquals(0, policy.getRenewalCount());
        assertNull(policy.getInceptionDate());
        assertEquals("TESTUSR", policy.getUpdatedBy());
    }

    @Test
    public void findByPolicyNumber_nullAgentAndBranch_mapToNull() {
        insertPolicy("POL-TEST0002", null, null);

        Policy policy = policyRepository.findByPolicyNumber("POL-TEST0002");

        assertNull(policy.getAgentCode());
        assertNull(policy.getBranchCode());
        assertEquals("C000000002", policy.getPolicyholderId());
    }

    @Test
    public void findByPolicyNumber_trimsPaddedCodes() {
        insertPolicy("POL-TEST0003", " AG12 ", " BR ");

        Policy policy = policyRepository.findByPolicyNumber("POL-TEST0003");

        assertEquals("AG12", policy.getAgentCode());
        assertEquals("BR", policy.getBranchCode());
    }

    @Test
    public void findCoveragesByPolicyNumber_mapsEveryColumn() {
        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-00000001");

        assertThat(coverages, hasSize(2));
        Coverage dwelling = coverages.get(0);
        assertEquals("POL-00000001", dwelling.getPolicyNumber());
        assertEquals(1, dwelling.getSequenceNum());
        assertEquals("DWEL", dwelling.getCoverageType());
        assertEquals("Dwelling Coverage", dwelling.getDescription());
        assertEquals(0, new BigDecimal("400000.00").compareTo(dwelling.getCoverageLimit()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(dwelling.getDeductible()));
        assertEquals(0, new BigDecimal("850.00").compareTo(dwelling.getPremium()));
        assertEquals(Date.valueOf("2025-01-01"), dwelling.getEffectiveDate());
        assertEquals(Date.valueOf("2026-01-01"), dwelling.getExpiryDate());
        assertEquals("AC", dwelling.getStatus());
        assertEquals(80, dwelling.getCoinsurancePct());
        assertEquals("IL0627", dwelling.getRatingTerritory());
        assertEquals("R1001", dwelling.getClassCode());
    }

    @Test
    public void findCoveragesByPolicyNumber_ordersBySequenceNumber() {
        insertPolicy("POL-TEST0004", "AG1", "B1");
        insertCoverage("POL-TEST0004", 3, "UMBR", "Umbrella", "IL0601", "A2010");
        insertCoverage("POL-TEST0004", 1, "LIAB", "Liability", "IL0601", "A2010");
        insertCoverage("POL-TEST0004", 2, "COLL", "Collision", "IL0601", "A2010");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-TEST0004");

        assertThat(coverages, hasSize(3));
        assertEquals(1, coverages.get(0).getSequenceNum());
        assertEquals("LIAB", coverages.get(0).getCoverageType());
        assertEquals(2, coverages.get(1).getSequenceNum());
        assertEquals(3, coverages.get(2).getSequenceNum());
        assertEquals("UMBR", coverages.get(2).getCoverageType());
    }

    @Test
    public void findCoveragesByPolicyNumber_nullOptionalColumns_mapToNull() {
        insertPolicy("POL-TEST0005", "AG1", "B1");
        insertCoverage("POL-TEST0005", 1, "LIAB", null, null, null);

        Coverage coverage = policyRepository.findCoveragesByPolicyNumber("POL-TEST0005").get(0);

        assertNull(coverage.getDescription());
        assertNull(coverage.getRatingTerritory());
        assertNull(coverage.getClassCode());
        assertEquals("AC", coverage.getStatus());
        assertEquals(100, coverage.getCoinsurancePct());
    }

    @Test
    public void findCoveragesByPolicyNumber_trimsPaddedValues() {
        insertPolicy("POL-TEST0006", "AG1", "B1");
        insertCoverage("POL-TEST0006", 1, "LIAB", "  Liability only   ", " IL06 ", " C50 ");

        Coverage coverage = policyRepository.findCoveragesByPolicyNumber("POL-TEST0006").get(0);

        assertEquals("Liability only", coverage.getDescription());
        assertEquals("IL06", coverage.getRatingTerritory());
        assertEquals("C50", coverage.getClassCode());
    }

    @Test
    public void findCoveragesByPolicyNumber_policyWithoutCoverages_returnsEmptyList() {
        insertPolicy("POL-TEST0007", "AG1", "B1");

        assertThat(policyRepository.findCoveragesByPolicyNumber("POL-TEST0007"), is(empty()));
        assertThat(policyRepository.findCoveragesByPolicyNumber("POL-99999999"), is(empty()));
    }
}
