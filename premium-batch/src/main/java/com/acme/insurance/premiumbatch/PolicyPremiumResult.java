package com.acme.insurance.premiumbatch;

import java.math.BigDecimal;

public record PolicyPremiumResult(
        String policyNumber,
        String policyType,
        BigDecimal basePremium,
        BigDecimal territoryFactor,
        BigDecimal classFactor,
        BigDecimal experienceMod,
        BigDecimal taxAmount,
        BigDecimal surcharge,
        BigDecimal finalPremium) {
}
