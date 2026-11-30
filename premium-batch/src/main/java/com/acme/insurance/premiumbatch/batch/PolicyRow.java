package com.acme.insurance.premiumbatch.batch;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One POL_CURSOR row (the POLICY-RECORD host variables fetched by 3100-FETCH-POLICY). */
public record PolicyRow(
        String policyNumber,
        String policyType,
        BigDecimal totalPremium,
        BigDecimal deductible,
        BigDecimal coverageLimit,
        LocalDate effectiveDate,
        LocalDate expiryDate) {
}
