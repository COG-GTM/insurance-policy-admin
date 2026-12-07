package com.acme.insurance.pas.repository;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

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
                "INSERT INTO ACMEINS.POLICIES (POLICY_NUMBER, POLICY_TYPE, POLICY_STATUS, "
                        + "EFFECTIVE_DATE, EXPIRY_DATE, POLICYHOLDER_ID, AGENT_CODE, BRANCH_CODE, "
                        + "TOTAL_PREMIUM, UW_STATUS, WEB_INDICATOR, API_FLAG, UPDATED_BY) "
                        + "VALUES (?, 'AUT', 'PN', '2025-02-01', '2026-02-01', 'C000000001', "
                        + "?, ?, 321.45, 'PN', 'N', 'N', 'TESTUSER')",
                policyNumber, agentCode, branchCode);
    }

    private void insertCoverage(String policyNumber, int seq, String type, String description,
                                String territory, String classCode) {
        jdbcTemplate.update(
                "INSERT INTO ACMEINS.COVERAGES (POLICY_NUMBER, SEQUENCE_NUM, COVERAGE_TYPE, "
                        + "DESCRIPTION, PREMIUM, EFFECTIVE_DATE, EXPIRY_DATE, STATUS, "
                        + "RATING_TERRITORY, CLASS_CODE) "
                        + "VALUES (?, ?, ?, ?, 10.00, '2025-02-01', '2026-02-01', 'AC', ?, ?)",
                policyNumber, seq, type, description, territory, classCode);
    }

    @Test
    public void findByPolicyNumber_mapsEveryColumn() {
        Policy policy = policyRepository.findByPolicyNumber("POL-00000001");

        assertNotNull(policy);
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
    public void findByPolicyNumber_unknownPolicy_returnsNull() {
        assertNull(policyRepository.findByPolicyNumber("POL-99999999"));
    }

    @Test
    public void findByPolicyNumber_nullOptionalCodes_mappedAsNull() {
        insertPolicy("POL-T0000001", null, null);

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000001");

        assertNotNull(policy);
        assertNull(policy.getAgentCode());
        assertNull(policy.getBranchCode());
        assertEquals("AUT", policy.getPolicyType());
        assertEquals("PN", policy.getPolicyStatus());
        assertEquals("TESTUSER", policy.getUpdatedBy());
    }

    @Test
    public void findByPolicyNumber_unsetNumericColumns_useSchemaDefaults() {
        insertPolicy("POL-T0000002", "AG9", "B1");

        Policy policy = policyRepository.findByPolicyNumber("POL-T0000002");

        assertEquals(0, BigDecimal.ZERO.compareTo(policy.getDeductible()));
        assertEquals(0, BigDecimal.ZERO.compareTo(policy.getCoverageLimit()));
        assertEquals(0, policy.getRenewalCount());
        assertEquals(0, policy.getRiskScore());
        assertNull(policy.getInceptionDate());
    }

    @Test
    @SuppressWarnings("unchecked")
    public void findByPolicyNumber_trimsPaddedCharColumns() throws Exception {
        // H2 strips CHAR padding on insert, so feed DB2-style padded values through a mocked ResultSet.
        JdbcTemplate mockJdbc = mock(JdbcTemplate.class);
        PolicyRepository repository = new PolicyRepository();
        ReflectionTestUtils.setField(repository, "jdbcTemplate", mockJdbc);
        repository.findByPolicyNumber("POL-T0000003");
        ArgumentCaptor<RowMapper> mapper = ArgumentCaptor.forClass(RowMapper.class);
        verify(mockJdbc).query(anyString(), any(Object[].class), mapper.capture());

        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(anyString())).thenReturn("XX  ");
        when(rs.getString("POLICY_NUMBER")).thenReturn("POL-T0000003");
        when(rs.getString("AGENT_CODE")).thenReturn("AG9   ");
        when(rs.getString("BRANCH_CODE")).thenReturn("B1  ");

        Policy policy = (Policy) mapper.getValue().mapRow(rs, 0);

        assertEquals("POL-T0000003", policy.getPolicyNumber());
        assertEquals("AG9", policy.getAgentCode());
        assertEquals("B1", policy.getBranchCode());
        assertEquals("XX", policy.getPolicyType());
        assertEquals("XX", policy.getUpdatedBy());
    }

    @Test
    public void findCoveragesByPolicyNumber_mapsEveryColumn() {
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
    }

    @Test
    public void findCoveragesByPolicyNumber_orderedBySequenceNumber() {
        insertPolicy("POL-T0000004", "AG9", "B1");
        insertCoverage("POL-T0000004", 3, "COLL", "Third", "IL0601", "A2010");
        insertCoverage("POL-T0000004", 1, "LIAB", "First", "IL0601", "A2010");
        insertCoverage("POL-T0000004", 2, "PERS", "Second", "IL0601", "A2010");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000004");

        assertEquals(3, coverages.size());
        assertEquals(1, coverages.get(0).getSequenceNum());
        assertEquals("LIAB", coverages.get(0).getCoverageType());
        assertEquals(2, coverages.get(1).getSequenceNum());
        assertEquals(3, coverages.get(2).getSequenceNum());
    }

    @Test
    public void findCoveragesByPolicyNumber_nullOptionalColumns_mappedAsNull() {
        insertPolicy("POL-T0000005", "AG9", "B1");
        insertCoverage("POL-T0000005", 1, "LIAB", null, null, null);

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000005");

        assertEquals(1, coverages.size());
        Coverage coverage = coverages.get(0);
        assertNull(coverage.getDescription());
        assertNull(coverage.getRatingTerritory());
        assertNull(coverage.getClassCode());
        assertEquals(100, coverage.getCoinsurancePct());
        assertEquals(0, BigDecimal.ZERO.compareTo(coverage.getCoverageLimit()));
    }

    @Test
    public void findCoveragesByPolicyNumber_policyWithoutCoverages_returnsEmptyList() {
        insertPolicy("POL-T0000006", "AG9", "B1");

        List<Coverage> coverages = policyRepository.findCoveragesByPolicyNumber("POL-T0000006");

        assertNotNull(coverages);
        assertTrue(coverages.isEmpty());
    }

    @Test
    public void findCoveragesByPolicyNumber_unknownPolicy_returnsEmptyList() {
        assertTrue(policyRepository.findCoveragesByPolicyNumber("POL-99999999").isEmpty());
    }
}
