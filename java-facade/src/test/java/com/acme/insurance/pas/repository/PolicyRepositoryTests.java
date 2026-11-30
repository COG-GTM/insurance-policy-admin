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
                "UW_STATUS, WEB_INDICATOR, API_FLAG, UPDATED_BY) " +
                "VALUES (?, 'AU', 'PN', '2025-07-01', '2026-07-01', 'C000000002', ?, ?, " +
                "'P', 'N', 'N', 'BATCH')",
                policyNumber, agentCode, branchCode);
    }

    private void insertCoverage(String policyNumber, int seq, String type, String description,
                                String territory, String classCode) {
        jdbcTemplate.update(
                "INSERT INTO ACMEINS.COVERAGES (POLICY_NUMBER, SEQUENCE_NUM, COVERAGE_TYPE, " +
                "DESCRIPTION, EFFECTIVE_DATE, EXPIRY_DATE, STATUS, RATING_TERRITORY, CLASS_CODE) " +
                "VALUES (?, ?, ?, ?, '2025-07-01', '2026-07-01', 'A', ?, ?)",
                policyNumber, seq, type, description, territory, classCode);
    }

    @Test
    public void findByPolicyNumber_mapsAllColumns() {
        Policy policy = policyRepository.findByPolicyNumber("POL-00000001");

        assertEquals("POL-00000001", policy.getPolicyNumber());
        assertEquals("HOM", policy.getPolicyType());
        assertEquals("AC", policy.getPolicyStatus());
        assertEquals(Date.valueOf("2025-01-01"), policy.getEffectiveDate());
        assertEquals(Date.valueOf("2026-01-01"), policy.getExpiryDate());
        assertEquals("C000000001", policy.getPolicyholderId());
        assertEquals("AG1001", policy.getAgentCode());
        assertEquals("CHI1", policy.getBranchCode());
        assertEquals(0, new BigDecimal("1250.00").compareTo(policy.getTotalPremium()));
        assertEquals(0, new BigDecimal("1000.00").compareTo(policy.getDeductible()));
        assertEquals(0, new BigDecimal("500000.00").compareTo(policy.getCoverageLimit()));
        assertEquals(Date.valueOf("2020-01-01"), policy.getInceptionDate());
        assertEquals(5, policy.getRenewalCount());
        assertEquals("AP", policy.getUwStatus());
        assertEquals(35, policy.getRiskScore());
        assertEquals("Y", policy.getWebIndicator());
        assertEquals("Y", policy.getApiFlag());
        assertNotNull(policy.getLastUpdated());
        assertEquals("TNGUYEN", policy.getUpdatedBy());
    }

    @Test
    public void findByPolicyNumber_unknownPolicyReturnsNull() {
        assertNull(policyRepository.findByPolicyNumber("POL-99999999"));
    }

    @Test
    public void findByPolicyNumber_nullPolicyNumberReturnsNull() {
        assertNull(policyRepository.findByPolicyNumber(null));
    }

    @Test
    public void findByPolicyNumber_trimsFixedWidthCharPadding() {
        insertPolicy("POL-TRIM", "AG7", "DT");

        Policy policy = policyRepository.findByPolicyNumber("POL-TRIM");

        assertEquals("POL-TRIM", policy.getPolicyNumber());
        assertEquals("AU", policy.getPolicyType());
        assertEquals("AG7", policy.getAgentCode());
        assertEquals("DT", policy.getBranchCode());
        assertEquals("P", policy.getUwStatus());
        assertEquals("BATCH", policy.getUpdatedBy());
    }

    @Test
    public void findByPolicyNumber_nullAgentAndBranchStayNull() {
        insertPolicy("POL-NOAGENT", null, null);

        Policy policy = policyRepository.findByPolicyNumber("POL-NOAGENT");

        assertNull(policy.getAgentCode());
        assertNull(policy.getBranchCode());
    }

    @Test
    public void findByPolicyNumber_appliesColumnDefaults() {
        insertPolicy("POL-DEFAULTS", "AG1", "B1");

        Policy policy = policyRepository.findByPolicyNumber("POL-DEFAULTS");

        assertEquals(0, BigDecimal.ZERO.compareTo(policy.getTotalPremium()));
        assertEquals(0, policy.getRenewalCount());
        assertEquals(0, policy.getRiskScore());
        assertNull(policy.getInceptionDate());
    }

    @Test
    public void findCoveragesByPolicyNumber_mapsAllColumnsInSequenceOrder() {
        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-00000001");

        assertEquals(2, coverages.size());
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
        assertEquals(2, coverages.get(1).getSequenceNum());
        assertEquals("PERS", coverages.get(1).getCoverageType());
    }

    @Test
    public void findCoveragesByPolicyNumber_ordersBySequenceNotInsertOrder() {
        insertPolicy("POL-ORDER", "AG1", "B1");
        insertCoverage("POL-ORDER", 3, "C", "Third", "T3", "K3");
        insertCoverage("POL-ORDER", 1, "A", "First", "T1", "K1");
        insertCoverage("POL-ORDER", 2, "B", "Second", "T2", "K2");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-ORDER");

        assertEquals(3, coverages.size());
        assertEquals("First", coverages.get(0).getDescription());
        assertEquals("Second", coverages.get(1).getDescription());
        assertEquals("Third", coverages.get(2).getDescription());
    }

    @Test
    public void findCoveragesByPolicyNumber_nullOptionalColumnsStayNullAndPaddingIsTrimmed() {
        insertPolicy("POL-NULLCOV", "AG1", "B1");
        insertCoverage("POL-NULLCOV", 1, "GL", null, null, null);

        Coverage coverage = policyRepository.findCoveragesByPolicyNumber("POL-NULLCOV").get(0);

        assertEquals("POL-NULLCOV", coverage.getPolicyNumber());
        assertEquals("GL", coverage.getCoverageType());
        assertEquals("A", coverage.getStatus());
        assertNull(coverage.getDescription());
        assertNull(coverage.getRatingTerritory());
        assertNull(coverage.getClassCode());
        assertEquals(100, coverage.getCoinsurancePct());
    }

    @Test
    public void findCoveragesByPolicyNumber_policyWithoutCoveragesReturnsEmptyList() {
        insertPolicy("POL-EMPTY", "AG1", "B1");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-EMPTY");

        assertNotNull(coverages);
        assertTrue(coverages.isEmpty());
    }

    @Test
    public void findCoveragesByPolicyNumber_unknownPolicyReturnsEmptyList() {
        assertTrue(policyRepository.findCoveragesByPolicyNumber("POL-99999999").isEmpty());
    }

    @Test
    public void findCoveragesByPolicyNumber_doesNotReturnOtherPoliciesCoverages() {
        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-00000002");

        assertEquals(2, coverages.size());
        for (Coverage coverage : coverages) {
            assertEquals("POL-00000002", coverage.getPolicyNumber());
        }
        assertEquals("LIAB", coverages.get(0).getCoverageType());
        assertEquals("COLL", coverages.get(1).getCoverageType());
    }
}
