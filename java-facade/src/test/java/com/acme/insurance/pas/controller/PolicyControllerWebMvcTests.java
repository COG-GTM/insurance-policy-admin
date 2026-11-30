package com.acme.insurance.pas.controller;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import com.acme.insurance.pas.repository.PolicyRepository;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.WebMvcTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.test.context.junit4.SpringRunner;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.util.Arrays;
import java.util.Collections;

import static org.hamcrest.Matchers.*;
import static org.mockito.BDDMockito.given;
import static org.mockito.Matchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@RunWith(SpringRunner.class)
@WebMvcTest(PolicyController.class)
public class PolicyControllerWebMvcTests {

    @Autowired
    private MockMvc mockMvc;

    @MockBean
    private PolicyRepository policyRepository;

    private static Policy policy(String number) {
        Policy policy = new Policy();
        policy.setPolicyNumber(number);
        policy.setPolicyType("AUT");
        policy.setTotalPremium(new BigDecimal("890.50"));
        return policy;
    }

    private static Coverage coverage(int seq, String type) {
        Coverage coverage = new Coverage();
        coverage.setSequenceNum(seq);
        coverage.setCoverageType(type);
        return coverage;
    }

    @Test
    public void getPolicy_passesPathVariableToRepositoryAndSerializesNulls() throws Exception {
        given(policyRepository.findByPolicyNumber("POL-00000002")).willReturn(policy("POL-00000002"));

        mockMvc.perform(get("/api/v1/policies/POL-00000002"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.policyNumber", is("POL-00000002")))
                .andExpect(jsonPath("$.totalPremium", is(890.5)))
                .andExpect(jsonPath("$.agentCode", nullValue()))
                .andExpect(jsonPath("$.renewalCount", is(0)));

        verify(policyRepository).findByPolicyNumber("POL-00000002");
    }

    @Test
    public void getPolicy_notFoundHasEmptyBody() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-404"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));
    }

    @Test
    public void getCoverages_missingPolicyDoesNotQueryCoverages() throws Exception {
        mockMvc.perform(get("/api/v1/policies/POL-404/coverages"))
                .andExpect(status().isNotFound())
                .andExpect(content().string(""));

        verify(policyRepository, never()).findCoveragesByPolicyNumber(anyString());
    }

    @Test
    public void getCoverages_existingPolicyWithNoCoveragesReturnsEmptyArray() throws Exception {
        given(policyRepository.findByPolicyNumber("POL-EMPTY")).willReturn(policy("POL-EMPTY"));
        given(policyRepository.findCoveragesByPolicyNumber("POL-EMPTY"))
                .willReturn(Collections.<Coverage>emptyList());

        mockMvc.perform(get("/api/v1/policies/POL-EMPTY/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(0)));
    }

    @Test
    public void getCoverages_returnsRepositoryOrder() throws Exception {
        given(policyRepository.findByPolicyNumber("POL-3")).willReturn(policy("POL-3"));
        given(policyRepository.findCoveragesByPolicyNumber("POL-3"))
                .willReturn(Arrays.asList(coverage(2, "PROD"), coverage(1, "PREM")));

        mockMvc.perform(get("/api/v1/policies/POL-3/coverages"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$", hasSize(2)))
                .andExpect(jsonPath("$[0].sequenceNum", is(2)))
                .andExpect(jsonPath("$[0].coverageType", is("PROD")))
                .andExpect(jsonPath("$[1].sequenceNum", is(1)))
                .andExpect(jsonPath("$[1].coverageType", is("PREM")));

        verify(policyRepository).findCoveragesByPolicyNumber("POL-3");
    }

    @Test
    public void writeMethodsAreNotSupported() throws Exception {
        mockMvc.perform(post("/api/v1/policies/POL-00000001"))
                .andExpect(status().isMethodNotAllowed());
    }
}
