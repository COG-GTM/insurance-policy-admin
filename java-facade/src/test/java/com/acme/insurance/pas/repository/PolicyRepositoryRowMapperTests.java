package com.acme.insurance.pas.repository;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.ResultSet;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.Assert.*;
import static org.mockito.Matchers.any;
import static org.mockito.Matchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * DB2 returns CHAR columns blank-padded to their declared width; H2 does not,
 * so trimming is checked here against a stubbed ResultSet.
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

    @SuppressWarnings("unchecked")
    private <T> void stubQueryWithRow(Map<String, String> strings) throws Exception {
        ResultSet rs = mock(ResultSet.class);
        when(rs.getString(anyString())).thenAnswer(inv -> strings.get((String) inv.getArguments()[0]));
        when(jdbcTemplate.query(anyString(), any(Object[].class), any(RowMapper.class))).thenAnswer(inv -> {
            RowMapper<T> mapper = (RowMapper<T>) inv.getArguments()[2];
            return Collections.singletonList(mapper.mapRow(rs, 0));
        });
    }

    @Test
    public void policyRowMapper_trimsBlankPaddedCharColumns() throws Exception {
        Map<String, String> row = new HashMap<>();
        row.put("POLICY_NUMBER", "POL-00000001");
        row.put("POLICY_TYPE", "AU ");
        row.put("POLICY_STATUS", "PN");
        row.put("POLICYHOLDER_ID", "C000000002");
        row.put("AGENT_CODE", "AG7   ");
        row.put("BRANCH_CODE", "DT  ");
        row.put("UW_STATUS", "P ");
        row.put("WEB_INDICATOR", "N");
        row.put("API_FLAG", "Y");
        row.put("UPDATED_BY", "BATCH   ");
        stubQueryWithRow(row);

        Policy policy = repository.findByPolicyNumber("POL-00000001");

        assertEquals("AU", policy.getPolicyType());
        assertEquals("AG7", policy.getAgentCode());
        assertEquals("DT", policy.getBranchCode());
        assertEquals("P", policy.getUwStatus());
        assertEquals("BATCH", policy.getUpdatedBy());
    }

    @Test
    public void coverageRowMapper_trimsBlankPaddedCharColumns() throws Exception {
        Map<String, String> row = new HashMap<>();
        row.put("POLICY_NUMBER", "POL-00000001");
        row.put("COVERAGE_TYPE", "GL  ");
        row.put("DESCRIPTION", "General Liability      ");
        row.put("STATUS", "A ");
        row.put("RATING_TERRITORY", "IL06  ");
        row.put("CLASS_CODE", "R1   ");
        stubQueryWithRow(row);

        List<Coverage> coverages = repository.findCoveragesByPolicyNumber("POL-00000001");

        assertEquals(1, coverages.size());
        Coverage coverage = coverages.get(0);
        assertEquals("GL", coverage.getCoverageType());
        assertEquals("General Liability", coverage.getDescription());
        assertEquals("A", coverage.getStatus());
        assertEquals("IL06", coverage.getRatingTerritory());
        assertEquals("R1", coverage.getClassCode());
    }
}
