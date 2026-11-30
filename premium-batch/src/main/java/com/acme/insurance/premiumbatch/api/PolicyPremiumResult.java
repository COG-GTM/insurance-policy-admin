package com.acme.insurance.premiumbatch.api;

import java.math.BigDecimal;
import java.time.LocalDate;

/** One rated policy; mirrors the PREMIUMS row written by 3300-WRITE-PREMIUM-RECORD. */
public record PolicyPremiumResult(
        String policyNumber,
        String policyType,
        int coverageSeq,
        LocalDate termEffectiveDate,
        LocalDate termExpiryDate,
        BigDecimal basePremium,
        BigDecimal territoryFactor,
        BigDecimal classFactor,
        BigDecimal experienceMod,
        BigDecimal scheduleMod,
        BigDecimal discountPct,
        BigDecimal taxAmount,
        BigDecimal surcharge,
        BigDecimal finalPremium,
        String installmentCode,
        LocalDate calcDate,
        String calcBy,
        Status status) {

    public static final BigDecimal UNIT_FACTOR = new BigDecimal("1.0000");
    public static final BigDecimal NO_DISCOUNT = new BigDecimal("0.00");

    public enum Status { UPDATED, ERROR }
}
