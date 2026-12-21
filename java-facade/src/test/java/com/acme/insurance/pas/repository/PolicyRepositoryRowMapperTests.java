package com.acme.insurance.pas.repository;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import org.junit.Before;
import org.junit.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.sql.Date;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThat;
import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyString;
import static org.mockito.Mockito.doReturn;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Unit tests for PolicyRepository's SQL parameters and DB2 row mapping
 * (CHAR padding trimmed, nullable columns mapped to null) using a mocked
 * JdbcTemplate and ResultSet.
 */
public class PolicyRepositoryRowMapperTests {

    private JdbcTemplate jdbcTemplate;
    private PolicyRepository repository;

    @Before
    public void setUp() {
        jdbcTemplate = mock(JdbcTemplate.class);
        repository = new PolicyRepository();
        ReflectionTestUtils.setField(repository, "jdbcTemplate", jdbcTemplate);
    }

    @Test
    public void findByPolicyNumber_returnsNullWhenNoRows() {
        doReturn(Collections.emptyList()).when(jdbcTemplate)
                .query(anyString(), any(Object[].class), any(RowMapper.class));

        assertThat(repository.findByPolicyNumber("POL-99999999"), is(nullValue()));
    }

    @Test
    public void findByPolicyNumber_returnsFirstRowAndBindsPolicyNumber() {
        Policy first = new Policy();
        first.setPolicyNumber("POL-00000001");
        Policy second = new Policy();
        second.setPolicyNumber("POL-00000002");
        doReturn(Arrays.asList(first, second)).when(jdbcTemplate)
                .query(anyString(), any(Object[].class), any(RowMapper.class));

        Policy result = repository.findByPolicyNumber("POL-00000001");

        assertThat(result, is(sameInstance(first)));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sql.capture(), args.capture(), any(RowMapper.class));
        assertThat(sql.getValue(), containsString("FROM ACMEINS.POLICIES"));
        assertThat(sql.getValue(), endsWith("WHERE POLICY_NUMBER = ?"));
        assertThat(args.getValue(), is(arrayContaining((Object) "POL-00000001")));
    }

    @Test
    public void findCoveragesByPolicyNumber_ordersBySequenceAndReturnsRows() {
        Coverage coverage = new Coverage();
        List<Coverage> rows = Collections.singletonList(coverage);
        doReturn(rows).when(jdbcTemplate)
                .query(anyString(), any(Object[].class), any(RowMapper.class));

        List<Coverage> result = repository.findCoveragesByPolicyNumber("POL-00000002");

        assertThat(result, is(sameInstance(rows)));
        ArgumentCaptor<String> sql = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Object[]> args = ArgumentCaptor.forClass(Object[].class);
        verify(jdbcTemplate).query(sql.capture(), args.capture(), any(RowMapper.class));
        assertThat(sql.getValue(), containsString("FROM ACMEINS.COVERAGES"));
        assertThat(sql.getValue(), endsWith("ORDER BY SEQUENCE_NUM"));
        assertThat(args.getValue(), is(arrayContaining((Object) "POL-00000002")));
    }

    @Test
    public void policyRowMapper_trimsCharColumnsAndMapsAllFields() throws SQLException {
        ResultSet rs = policyResultSet();
        when(rs.getString("AGENT_CODE")).thenReturn("AG10  ");
        when(rs.getString("BRANCH_CODE")).thenReturn("CHI ");

        Policy policy = policyMapper().mapRow(rs, 0);

        assertThat(policy.getPolicyNumber(), is("POL-0000001"));
        assertThat(policy.getPolicyType(), is("HOM"));
        assertThat(policy.getPolicyStatus(), is("AC"));
        assertThat(policy.getEffectiveDate(), is((java.util.Date) Date.valueOf("2025-01-01")));
        assertThat(policy.getExpiryDate(), is((java.util.Date) Date.valueOf("2026-01-01")));
        assertThat(policy.getPolicyholderId(), is("C00000001"));
        assertThat(policy.getAgentCode(), is("AG10"));
        assertThat(policy.getBranchCode(), is("CHI"));
        assertThat(policy.getTotalPremium(), is(new BigDecimal("1250.00")));
        assertThat(policy.getDeductible(), is(new BigDecimal("1000.00")));
        assertThat(policy.getCoverageLimit(), is(new BigDecimal("500000.00")));
        assertThat(policy.getInceptionDate(), is((java.util.Date) Date.valueOf("2020-01-01")));
        assertThat(policy.getRenewalCount(), is(5));
        assertThat(policy.getUwStatus(), is("AP"));
        assertThat(policy.getRiskScore(), is(35));
        assertThat(policy.getWebIndicator(), is("Y"));
        assertThat(policy.getApiFlag(), is("N"));
        assertThat(policy.getLastUpdated(),
                is((java.util.Date) Timestamp.valueOf("2025-01-02 03:04:05")));
        assertThat(policy.getUpdatedBy(), is("TNGUYEN"));
    }

    @Test
    public void policyRowMapper_mapsNullAgentAndBranchCodesToNull() throws SQLException {
        ResultSet rs = policyResultSet();
        when(rs.getString("AGENT_CODE")).thenReturn(null);
        when(rs.getString("BRANCH_CODE")).thenReturn(null);

        Policy policy = policyMapper().mapRow(rs, 0);

        assertThat(policy.getAgentCode(), is(nullValue()));
        assertThat(policy.getBranchCode(), is(nullValue()));
        assertThat(policy.getPolicyNumber(), is("POL-0000001"));
    }

    @Test
    public void coverageRowMapper_trimsCharColumnsAndMapsAllFields() throws SQLException {
        ResultSet rs = coverageResultSet();
        when(rs.getString("DESCRIPTION")).thenReturn("Dwelling Coverage   ");
        when(rs.getString("RATING_TERRITORY")).thenReturn("IL06  ");
        when(rs.getString("CLASS_CODE")).thenReturn("R100 ");

        Coverage coverage = coverageMapper().mapRow(rs, 0);

        assertThat(coverage.getPolicyNumber(), is("POL-0000001"));
        assertThat(coverage.getSequenceNum(), is(1));
        assertThat(coverage.getCoverageType(), is("DWL"));
        assertThat(coverage.getDescription(), is("Dwelling Coverage"));
        assertThat(coverage.getCoverageLimit(), is(new BigDecimal("400000.00")));
        assertThat(coverage.getDeductible(), is(new BigDecimal("1000.00")));
        assertThat(coverage.getPremium(), is(new BigDecimal("850.00")));
        assertThat(coverage.getEffectiveDate(), is((java.util.Date) Date.valueOf("2025-01-01")));
        assertThat(coverage.getExpiryDate(), is((java.util.Date) Date.valueOf("2026-01-01")));
        assertThat(coverage.getStatus(), is("AC"));
        assertThat(coverage.getCoinsurancePct(), is(80));
        assertThat(coverage.getRatingTerritory(), is("IL06"));
        assertThat(coverage.getClassCode(), is("R100"));
    }

    @Test
    public void coverageRowMapper_mapsNullOptionalColumnsToNull() throws SQLException {
        ResultSet rs = coverageResultSet();
        when(rs.getString("DESCRIPTION")).thenReturn(null);
        when(rs.getString("RATING_TERRITORY")).thenReturn(null);
        when(rs.getString("CLASS_CODE")).thenReturn(null);

        Coverage coverage = coverageMapper().mapRow(rs, 0);

        assertThat(coverage.getDescription(), is(nullValue()));
        assertThat(coverage.getRatingTerritory(), is(nullValue()));
        assertThat(coverage.getClassCode(), is(nullValue()));
        assertThat(coverage.getCoverageType(), is("DWL"));
    }

    @Test(expected = SQLException.class)
    public void policyRowMapper_propagatesSqlException() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("POLICY_NUMBER")).thenThrow(new SQLException("connection reset"));

        policyMapper().mapRow(rs, 0);
    }

    @SuppressWarnings("unchecked")
    private RowMapper<Policy> policyMapper() {
        doReturn(Collections.emptyList()).when(jdbcTemplate)
                .query(anyString(), any(Object[].class), any(RowMapper.class));
        repository.findByPolicyNumber("POL-0000001");
        ArgumentCaptor<RowMapper> mapper = ArgumentCaptor.forClass(RowMapper.class);
        verify(jdbcTemplate).query(anyString(), any(Object[].class), mapper.capture());
        return mapper.getValue();
    }

    @SuppressWarnings("unchecked")
    private RowMapper<Coverage> coverageMapper() {
        doReturn(Collections.emptyList()).when(jdbcTemplate)
                .query(anyString(), any(Object[].class), any(RowMapper.class));
        repository.findCoveragesByPolicyNumber("POL-0000001");
        ArgumentCaptor<RowMapper> mapper = ArgumentCaptor.forClass(RowMapper.class);
        verify(jdbcTemplate).query(anyString(), any(Object[].class), mapper.capture());
        return mapper.getValue();
    }

    private ResultSet policyResultSet() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("POLICY_NUMBER")).thenReturn("POL-0000001 ");
        when(rs.getString("POLICY_TYPE")).thenReturn("HOM");
        when(rs.getString("POLICY_STATUS")).thenReturn("AC");
        when(rs.getDate("EFFECTIVE_DATE")).thenReturn(Date.valueOf("2025-01-01"));
        when(rs.getDate("EXPIRY_DATE")).thenReturn(Date.valueOf("2026-01-01"));
        when(rs.getString("POLICYHOLDER_ID")).thenReturn("C00000001 ");
        when(rs.getBigDecimal("TOTAL_PREMIUM")).thenReturn(new BigDecimal("1250.00"));
        when(rs.getBigDecimal("DEDUCTIBLE")).thenReturn(new BigDecimal("1000.00"));
        when(rs.getBigDecimal("COVERAGE_LIMIT")).thenReturn(new BigDecimal("500000.00"));
        when(rs.getDate("INCEPTION_DATE")).thenReturn(Date.valueOf("2020-01-01"));
        when(rs.getInt("RENEWAL_COUNT")).thenReturn(5);
        when(rs.getString("UW_STATUS")).thenReturn("AP");
        when(rs.getInt("RISK_SCORE")).thenReturn(35);
        when(rs.getString("WEB_INDICATOR")).thenReturn("Y");
        when(rs.getString("API_FLAG")).thenReturn("N");
        when(rs.getTimestamp("LAST_UPDATED")).thenReturn(Timestamp.valueOf("2025-01-02 03:04:05"));
        when(rs.getString("UPDATED_BY")).thenReturn("TNGUYEN ");
        return rs;
    }

    private ResultSet coverageResultSet() throws SQLException {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString("POLICY_NUMBER")).thenReturn("POL-0000001 ");
        when(rs.getInt("SEQUENCE_NUM")).thenReturn(1);
        when(rs.getString("COVERAGE_TYPE")).thenReturn("DWL ");
        when(rs.getBigDecimal("COVERAGE_LIMIT")).thenReturn(new BigDecimal("400000.00"));
        when(rs.getBigDecimal("DEDUCTIBLE")).thenReturn(new BigDecimal("1000.00"));
        when(rs.getBigDecimal("PREMIUM")).thenReturn(new BigDecimal("850.00"));
        when(rs.getDate("EFFECTIVE_DATE")).thenReturn(Date.valueOf("2025-01-01"));
        when(rs.getDate("EXPIRY_DATE")).thenReturn(Date.valueOf("2026-01-01"));
        when(rs.getString("STATUS")).thenReturn("AC");
        when(rs.getInt("COINSURANCE_PCT")).thenReturn(80);
        return rs;
    }
}
