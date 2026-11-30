package com.acme.insurance.premiumbatch;

import java.math.BigDecimal;

/** Working-storage results of PREMBAT 3200-CALCULATE-PREMIUM for one policy. */
public record PremiumCalculation(
        BigDecimal basePremium,
        BigDecimal territoryFactor,
        BigDecimal classFactor,
        BigDecimal experienceMod,
        BigDecimal modPremium,
        BigDecimal taxAmount,
        BigDecimal surcharge,
        BigDecimal finalPremium) {
}
