package com.acme.insurance.premiumbatch.calc;

import java.math.BigDecimal;

/** WS-CALC-FIELDS after 3200-CALCULATE-PREMIUM. */
public record PremiumBreakdown(
        BigDecimal basePremium,
        BigDecimal territoryPremium,
        BigDecimal classPremium,
        BigDecimal modPremium,
        BigDecimal taxAmount,
        BigDecimal surcharge,
        BigDecimal finalPremium) {
}
