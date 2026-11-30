package com.acme.insurance.premiumbatch.batch;

import com.acme.insurance.premiumbatch.calc.PremiumBreakdown;

/** A policy together with its 3200-CALCULATE-PREMIUM result. */
public record RatedPolicy(PolicyRow policy, PremiumBreakdown premium) {
}
