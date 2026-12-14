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
import static org.junit.Assert.*;

@RunWith(SpringRunner.class)
@SpringBootTest
@Transactional
public class PolicyRepositoryTests {

    private static final String INSERT_POLICY_SQL =
            "INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, POLICY_STATUS, " +
            "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID, AGENT_CODE, BRANCH_CODE, " +
            "UW_STATUS, WEB_INDICATOR, API_FLAG, UPDATED_BY) " +
            "VALUES (?, 'AUT', 'PN', '2025-02-01', '2026-02-01', 'C000000002', ?, ?, ?, 'N', 'N', 'TEST')";

    private static final String INSERT_COVERAGE_SQL =
            "INSERT INTO ACMEINS.COVERAGES (POLICY_NUMBER, SEQUENCE_NUM, COVERAGE_TYPE, " +
            "DESCRIPTION, EFFECTIVE_DATE, EXPIRY_DATE, RATING_TERRITORY, CLASS_CODE) " +
            "VALUES (?, ?, ?, ?, '2025-02-01', '2026-02-01', ?, ?)";

    @Autowired
    private PolicyRepository policyRepository;

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    public void findByPolicyNumber_mapsEveryColumn() {
        Policy policy = policyRepository.findByPolicyNumber("POL-00000002");

        assertNotNull(policy);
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
    public void findByPolicyNumber_nullOptionalCodes_mapToNull() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000001", null, null, "PN");

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000001");

        assertNotNull(policy);
        assertNull(policy.getAgentCode());
        assertNull(policy.getBranchCode());
        assertEquals("PN", policy.getPolicyStatus());
        assertEquals("TEST", policy.getUpdatedBy());
    }

    @Test
    public void findByPolicyNumber_columnDefaults_areMapped() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000002", "AG1", "B1", "PN");

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000002");

        assertEquals("AG1", policy.getAgentCode());
        assertEquals("B1", policy.getBranchCode());
        assertEquals(0, BigDecimal.ZERO.compareTo(policy.getTotalPremium()));
        assertEquals(0, policy.getRenewalCount());
        assertEquals(0, policy.getRiskScore());
        assertNull(policy.getInceptionDate());
    }

    @Test
    public void findByPolicyNumber_shortKeyInFixedWidthColumn_isTrimmed() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T3", "AG1  ", "B1  ", "PN");

        Policy policy = policyRepository.findByPolicyNumber("POL-T3");

        assertNotNull(policy);
        assertEquals("POL-T3", policy.getPolicyNumber());
        assertEquals("AG1", policy.getAgentCode());
        assertEquals("B1", policy.getBranchCode());
    }

    @Ignore("Suspected bug: UW_STATUS is nullable but PolicyRowMapper calls trim() unconditionally, "
            + "so a NULL value throws NullPointerException (HTTP 500). See PR description.")
    @Test
    public void findByPolicyNumber_nullUwStatus_mapsToNull() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000004", "AG1", "B1", null);

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000004");

        assertNotNull(policy);
        assertNull(policy.getUwStatus());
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
    public void findCoveragesByPolicyNumber_orderedBySequenceNumber() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000005", "AG1", "B1", "PN");
        jdbcTemplate.update(INSERT_COVERAGE_SQL, "POL-T0000005", 3, "COLL", "Third", "IL0601", "A2010");
        jdbcTemplate.update(INSERT_COVERAGE_SQL, "POL-T0000005", 1, "LIAB", "First", "IL0601", "A2010");
        jdbcTemplate.update(INSERT_COVERAGE_SQL, "POL-T0000005", 2, "COMP", "Second", "IL0601", "A2010");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000005");

        assertThat(coverages, hasSize(3));
        assertEquals(1, coverages.get(0).getSequenceNum());
        assertEquals(2, coverages.get(1).getSequenceNum());
        assertEquals(3, coverages.get(2).getSequenceNum());
        assertEquals("LIAB", coverages.get(0).getCoverageType());
    }

    @Test
    public void findCoveragesByPolicyNumber_nullOptionalColumns_mapToNullAndDefaults() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000006", "AG1", "B1", "PN");
        jdbcTemplate.update(INSERT_COVERAGE_SQL, "POL-T0000006", 1, "LIAB", null, null, null);

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000006");

        assertThat(coverages, hasSize(1));
        Coverage coverage = coverages.get(0);
        assertNull(coverage.getDescription());
        assertNull(coverage.getRatingTerritory());
        assertNull(coverage.getClassCode());
        assertEquals("AC", coverage.getStatus());
        assertEquals(100, coverage.getCoinsurancePct());
        assertEquals(0, BigDecimal.ZERO.compareTo(coverage.getPremium()));
    }

    @Test
    public void findCoveragesByPolicyNumber_paddedValues_areTrimmed() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000007", "AG1", "B1", "PN");
        jdbcTemplate.update(INSERT_COVERAGE_SQL, "POL-T0000007", 1, "UMB", "  Umbrella  ", "IL01", "C1");

        Coverage coverage = policyRepository.findCoveragesByPolicyNumber("POL-T0000007").get(0);

        assertEquals("UMB", coverage.getCoverageType());
        assertEquals("Umbrella", coverage.getDescription());
        assertEquals("IL01", coverage.getRatingTerritory());
        assertEquals("C1", coverage.getClassCode());
    }

    @Test
    public void findCoveragesByPolicyNumber_policyWithoutCoverages_returnsEmptyList() {
        jdbcTemplate.update(INSERT_POLICY_SQL, "POL-T0000008", "AG1", "B1", "PN");

        assertThat(policyRepository.findCoveragesByPolicyNumber("POL-T0000008"), is(empty()));
    }

    @Test
    public void findCoveragesByPolicyNumber_unknownPolicy_returnsEmptyList() {
        assertThat(policyRepository.findCoveragesByPolicyNumber("POL-99999999"), is(empty()));
    }
}
