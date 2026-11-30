package com.acme.insurance.premiumbatch.calc;

import com.acme.insurance.premiumbatch.batch.PolicyRow;
import com.acme.insurance.premiumbatch.batch.RatedPolicy;
import java.math.BigDecimal;
import org.springframework.batch.item.ItemProcessor;
import org.springframework.stereotype.Component;

/**
 * Port of PREMBAT paragraph 3200-CALCULATE-PREMIUM. Every COMPUTE in the paragraph lacks a
 * ROUNDED clause, so each intermediate result is truncated into its WS-CALC-FIELDS PICTURE.
 */
@Component
public class PremiumCalculator implements ItemProcessor<PolicyRow, RatedPolicy> {

    /** WS-TAX-RATE PIC S9(01)V9999 COMP-3 VALUE 0.0350. */
    public static final BigDecimal TAX_RATE = Pic.S9_01V9999.store(new BigDecimal("0.0350"));
    /** Regulatory surcharge, flat $25 per policy. */
    public static final BigDecimal SURCHARGE = Pic.S9_07V99.store(new BigDecimal("25.00"));

    private static final BigDecimal TERRITORY_FACTOR = new BigDecimal("1.00");
    private static final BigDecimal CLASS_FACTOR = new BigDecimal("1.00");
    private static final BigDecimal EXPERIENCE_MOD = new BigDecimal("1.00");

    /** EVALUATE TRUE over the POLICY-TYPE 88-levels in POLICY-RECORD.cpy. */
    public static BigDecimal baseRate(String policyType) {
        String type = policyType == null ? "" : policyType.stripTrailing();
        return switch (type) {
            case "AUT" -> new BigDecimal("850.00");
            case "HOM" -> new BigDecimal("1200.00");
            case "COM" -> new BigDecimal("5000.00");
            case "LIF" -> new BigDecimal("400.00");
            case "HLT" -> new BigDecimal("3500.00");
            default -> new BigDecimal("1000.00");
        };
    }

    public PremiumBreakdown calculate(String policyType) {
        return rate(baseRate(policyType));
    }

    /** The COMPUTE chain from MOVE ... TO WS-BASE-PREMIUM onwards. */
    public PremiumBreakdown rate(BigDecimal basePremium) {
        BigDecimal base = Pic.S9_09V99.store(basePremium);
        BigDecimal terr = Pic.S9_09V99.store(base.multiply(TERRITORY_FACTOR));
        BigDecimal cls = Pic.S9_09V99.store(terr.multiply(CLASS_FACTOR));
        BigDecimal mod = Pic.S9_09V99.store(cls.multiply(EXPERIENCE_MOD));
        BigDecimal tax = Pic.S9_07V99.store(mod.multiply(TAX_RATE));
        BigDecimal surcharge = SURCHARGE;
        BigDecimal fin = Pic.S9_09V99.store(mod.add(tax).add(surcharge));
        return new PremiumBreakdown(base, terr, cls, mod, tax, surcharge, fin);
    }

    @Override
    public RatedPolicy process(PolicyRow policy) {
        return new RatedPolicy(policy, calculate(policy.policyType()));
    }
}
