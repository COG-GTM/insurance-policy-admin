package com.acme.insurance.premiumbatch;

import java.math.BigDecimal;
import java.math.RoundingMode;
import org.springframework.stereotype.Component;

/**
 * Port of PREMBAT {@code 3200-CALCULATE-PREMIUM}.
 *
 * <p>Every COBOL {@code COMPUTE} without {@code ROUNDED} truncates to the target picture
 * (S9(n)V99), so each intermediate result is cut to 2 decimals with {@link RoundingMode#DOWN}.
 */
@Component
public class PremiumCalculator {

    static final BigDecimal FACTOR_DEFAULT = new BigDecimal("1.00");
    static final BigDecimal FACTOR_REPORTED = new BigDecimal("1.0000");
    static final BigDecimal TAX_RATE = new BigDecimal("0.0350");
    static final BigDecimal SURCHARGE = new BigDecimal("25.00");

    public PremiumCalculation calculate(String policyType) {
        return calculate(basePremium(policyType));
    }

    PremiumCalculation calculate(BigDecimal basePremium) {
        BigDecimal base = money(basePremium);
        BigDecimal terrPremium = money(base.multiply(FACTOR_DEFAULT));
        BigDecimal classPremium = money(terrPremium.multiply(FACTOR_DEFAULT));
        BigDecimal modPremium = money(classPremium.multiply(FACTOR_DEFAULT));
        BigDecimal tax = money(modPremium.multiply(TAX_RATE));
        BigDecimal finalPremium = money(modPremium.add(tax).add(SURCHARGE));
        return new PremiumCalculation(base, FACTOR_REPORTED, FACTOR_REPORTED, FACTOR_REPORTED,
                modPremium, tax, SURCHARGE, finalPremium);
    }

    /** EVALUATE TRUE on the POLICY-TYPE 88-levels; WHEN OTHER (incl. CGL) is 1000.00. */
    static BigDecimal basePremium(String policyType) {
        String type = policyType == null ? "" : policyType.strip();
        return switch (type) {
            case "AUT" -> new BigDecimal("850.00");
            case "HOM" -> new BigDecimal("1200.00");
            case "COM" -> new BigDecimal("5000.00");
            case "LIF" -> new BigDecimal("400.00");
            case "HLT" -> new BigDecimal("3500.00");
            default -> new BigDecimal("1000.00");
        };
    }

    private static BigDecimal money(BigDecimal value) {
        return value.setScale(2, RoundingMode.DOWN);
    }
}
