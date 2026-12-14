package com.acme.insurance.pas.controller;

import com.acme.insurance.pas.model.Coverage;
import com.acme.insurance.pas.model.Policy;
import com.acme.insurance.pas.repository.PolicyRepository;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.runners.MockitoJUnitRunner;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;

import java.util.Arrays;
import java.util.Collections;
import java.util.List;

import static org.junit.Assert.*;
import static org.mockito.Mockito.*;

@RunWith(MockitoJUnitRunner.class)
public class PolicyControllerUnitTests {

    @Mock
    private PolicyRepository policyRepository;

    @InjectMocks
    private PolicyController policyController;

    @Test
    public void getPolicy_found_returnsOkWithRepositoryPolicy() {
        Policy policy = new Policy();
        policy.setPolicyNumber("POL-1");
        when(policyRepository.findByPolicyNumber("POL-1")).thenReturn(policy);

        ResponseEntity<Policy> response = policyController.getPolicy("POL-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertSame(policy, response.getBody());
    }

    @Test
    public void getPolicy_missing_returnsNotFoundWithoutBody() {
        ResponseEntity<Policy> response = policyController.getPolicy("POL-404");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNull(response.getBody());
        verify(policyRepository).findByPolicyNumber("POL-404");
    }

    @Test
    public void getCoverages_missingPolicy_doesNotQueryCoverages() {
        ResponseEntity<List<Coverage>> response = policyController.getCoverages("POL-404");

        assertEquals(HttpStatus.NOT_FOUND, response.getStatusCode());
        assertNull(response.getBody());
        verify(policyRepository, never()).findCoveragesByPolicyNumber(anyString());
    }

    @Test
    public void getCoverages_existingPolicy_returnsCoveragesInRepositoryOrder() {
        Coverage first = new Coverage();
        first.setSequenceNum(2);
        Coverage second = new Coverage();
        second.setSequenceNum(1);
        when(policyRepository.findByPolicyNumber("POL-1")).thenReturn(new Policy());
        when(policyRepository.findCoveragesByPolicyNumber("POL-1")).thenReturn(Arrays.asList(first, second));

        ResponseEntity<List<Coverage>> response = policyController.getCoverages("POL-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertEquals(Arrays.asList(first, second), response.getBody());
    }

    @Test
    public void getCoverages_existingPolicyWithoutCoverages_returnsOkEmptyList() {
        when(policyRepository.findByPolicyNumber("POL-1")).thenReturn(new Policy());
        when(policyRepository.findCoveragesByPolicyNumber("POL-1")).thenReturn(Collections.<Coverage>emptyList());

        ResponseEntity<List<Coverage>> response = policyController.getCoverages("POL-1");

        assertEquals(HttpStatus.OK, response.getStatusCode());
        assertTrue(response.getBody().isEmpty());
    }
}
