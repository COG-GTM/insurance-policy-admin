package com.acme.insurance.premiumbatch.batch;

import com.acme.insurance.premiumbatch.api.BatchRunResult;
import com.acme.insurance.premiumbatch.api.PolicyError;
import com.acme.insurance.premiumbatch.api.PolicyPremiumResult;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;

/** State of one run: the WS-POLICIES-* counters, per-policy results and the PREMRPT spool. */
public class RunAccumulator {

    private final LocalDate runDate;
    private final List<PolicyPremiumResult> results = new ArrayList<>();
    private final List<PolicyError> errors = new ArrayList<>();
    private List<String> reportLines = List.of();
    private long policiesRead;
    private long policiesUpdated;
    private long policiesError;

    public RunAccumulator(LocalDate runDate) {
        this.runDate = runDate;
    }

    public LocalDate runDate() {
        return runDate;
    }

    public void policyRead() {
        policiesRead++;
    }

    public void updated(PolicyPremiumResult result) {
        policiesUpdated++;
        results.add(result);
    }

    public void failed(PolicyPremiumResult result, PolicyError error) {
        policiesError++;
        results.add(result);
        errors.add(error);
    }

    public List<PolicyPremiumResult> results() {
        return List.copyOf(results);
    }

    public long policiesRead() {
        return policiesRead;
    }

    public long policiesUpdated() {
        return policiesUpdated;
    }

    public long policiesError() {
        return policiesError;
    }

    public void reportLines(List<String> lines) {
        this.reportLines = List.copyOf(lines);
    }

    public BatchRunResult toResult(String runId, Instant startedAt, Instant completedAt) {
        boolean warnings = policiesError > 0;
        BigDecimal total = results.stream()
                .map(PolicyPremiumResult::finalPremium)
                .reduce(new BigDecimal("0.00"), BigDecimal::add);
        return new BatchRunResult(
                runId,
                runDate,
                startedAt,
                completedAt,
                warnings ? BatchRunResult.Status.COMPLETED_WITH_WARNINGS : BatchRunResult.Status.COMPLETED,
                warnings ? 4 : 0,
                policiesRead,
                policiesUpdated,
                policiesError,
                total,
                List.copyOf(results),
                List.copyOf(errors),
                reportLines);
    }
}
