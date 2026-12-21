package com.acme.insurance.pas.controller;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import com.acme.insurance.pas.repository.PolicyRepository;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.web.util.NestedServletException;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;

import static org.hamcrest.Matchers.*;
import static org.junit.Assert.assertThat;
import static org.junit.Assert.fail;
import static org.mockito.Matchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Web-layer tests for PolicyController with a mocked PolicyRepository.
 */
@RunWith(SpringRunner.class)
@WebMvcTest(PolicyController.class)
public class PolicyControllerUnitTests {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PolicyRepository policyRepository;

    @Test
    public void getPolicy_passesPathVariableAndSerializesPolicy() throws Exception {
        Policy policy = new Policy();
        policy.setPolicyNumber("POL-00000042");
        policy.setPolicyType("AUT");
        policy.setTotalPremium(new BigDecimal("99.95"));
        policy.setRenewalCount(7);
        when(policyRepository.findByPolicyNumber("POL-00000042")).thenReturn(policy);

        mockMvc.perform(get("/api/v1/policies/POL-00000042"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON_UTF8))
                .andExpect(jsonPath("$.policyNumber", is("POL-00000042")))
                .andExpect(jsonPath("$.policyType", is("AUT")))
                .andExpect(jsonPath("$.totalPremium", is(99.95)))
                .andExpect(jsonPath("$.renewalCount", is(7)))
                .andExpect(jsonPath("$.agentCode", is(nullValue())));

        verify(policyRepository).findByPolicyNumber("POL-00000042");
        verifyNoMoreInteractions(policyRepository);
    }

    @Test
    public void getPolicy_notFoundReturnsEmptyBody() throws Exception {
        when(policyRepository.findByPolicyNumber(anyString())).thenReturn(null);

        mockMvc.perform(get("/api/v1/policies/POL-00000099"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    public void getCoverages_missingPolicySkipsCoverageLookup() throws Exception {
        when(policyRepository.findByPolicyNumber("POL-00000099")).thenReturn(null);

        mockMvc.perform(get("/api/v1/policies/POL-00000099/coverages"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));

        verify(policyRepository).findByPolicyNumber("POL-00000099");
        verify(policyRepository, never()).findCoveragesByPolicyNumber(anyString());
    }

    @Test
    public void getCoverages_existingPolicyWithoutCoveragesReturnsEmptyArray() throws Exception {
        when(policyRepository.findByPolicyNumber("POL-00000042")).thenReturn(new Policy());
        when(policyRepository.findCoveragesByPolicyNumber("POL-00000042"))
                .thenReturn(Collections.<Coverage>emptyList());

        mockMvc.perform(get("/api/v1/policies/POL-00000042/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    public void getCoverages_returnsRepositoryRowsInOrder() throws Exception {
        Coverage liability = new Coverage();
        liability.setSequenceNum(1);
        liability.setCoverageType("LIAB");
        liability.setCoinsurancePct(100);
        Coverage collision = new Coverage();
        collision.setSequenceNum(2);
        collision.setCoverageType("COLL");
        collision.setPremium(new BigDecimal("440.00"));
        when(policyRepository.findByPolicyNumber("POL-00000042")).thenReturn(new Policy());
        when(policyRepository.findCoveragesByPolicyNumber("POL-00000042"))
                .thenReturn(Arrays.asList(liability, collision));

        mockMvc.perform(get("/api/v1/policies/POL-00000042/coverages"))
                .andExpect(status().isOk())
                .andExpect(content().contentType(MediaType.APPLICATION_JSON_UTF8))
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].sequenceNum", is(1)))
                .andExpect(jsonPath("$[0].coverageType", is("LIAB")))
                .andExpect(jsonPath("$[0].coinsurancePct", is(100)))
                .andExpect(jsonPath("$[1].sequenceNum", is(2)))
                .andExpect(jsonPath("$[1].coverageType", is("COLL")))
                .andExpect(jsonPath("$[1].premium", is(440.0)));
    }

    @Test
    public void getPolicy_dataAccessFailureIsNotSwallowed() throws Exception {
        when(policyRepository.findByPolicyNumber("POL-00000001"))
                .thenThrow(new DataAccessResourceFailureException("DB2 unavailable"));

        try {
            mockMvc.perform(get("/api/v1/policies/POL-00000001"));
            fail("expected the data access failure to propagate");
        } catch (NestedServletException e) {
            assertThat(e.getCause(), is(instanceOf(DataAccessResourceFailureException.class)));
        }
    }
}
