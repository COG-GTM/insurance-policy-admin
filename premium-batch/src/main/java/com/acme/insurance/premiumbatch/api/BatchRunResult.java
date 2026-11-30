package com.acme.insurance.premiumbatch.api;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/** premium-batch/contract/batch-run-result.schema.json */
public record BatchRunResult(
        String runId,
        LocalDate runDate,
        Instant startedAt,
        Instant completedAt,
        Status status,
        int returnCode,
        long policiesRead,
        long policiesUpdated,
        long policiesError,
        BigDecimal totalFinalPremium,
        List<PolicyPremiumResult> results,
        List<PolicyError> errors,
        List<String> reportLines) {

    public enum Status { COMPLETED, COMPLETED_WITH_WARNINGS }
}
