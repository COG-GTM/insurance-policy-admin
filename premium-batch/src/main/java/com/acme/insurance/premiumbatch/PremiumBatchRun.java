package com.acme.insurance.premiumbatch;

import com.fasterxml.jackson.annotation.JsonIgnore;
import com.fasterxml.jackson.annotation.JsonPropertyOrder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

@JsonPropertyOrder({"runId", "runDate", "status", "returnCode", "policiesRead", "policiesUpdated",
        "policiesError", "totalFinalPremium", "results"})
public record PremiumBatchRun(
        String runId,
        LocalDate runDate,
        String status,
        int returnCode,
        int policiesRead,
        int policiesUpdated,
        int policiesError,
        BigDecimal totalFinalPremium,
        List<PolicyPremiumResult> results,
        @JsonIgnore String report) {

    public static final String COMPLETED = "COMPLETED";
    public static final String COMPLETED_WITH_WARNINGS = "COMPLETED_WITH_WARNINGS";
}
