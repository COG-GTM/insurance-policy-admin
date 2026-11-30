package com.acme.insurance.premiumbatch.calc;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.api.Test;

/** Golden values for paragraph 3200-CALCULATE-PREMIUM. */
class PremiumCalculatorTest {

    private final PremiumCalculator calculator = new PremiumCalculator();

    private static BigDecimal d(String v) {
        return new BigDecimal(v);
    }

    @ParameterizedTest(name = "{0} -> base {1}, tax {2}, final {3}")
    @CsvSource({
        "AUT, 850.00, 29.75, 904.75",
        "HOM, 1200.00, 42.00, 1267.00",
        "COM, 5000.00, 175.00, 5200.00",
        "LIF, 400.00, 14.00, 439.00",
        "HLT, 3500.00, 122.50, 3647.50",
        // CGL is not one of the POLICY-TYPE 88-levels, so it rates as WHEN OTHER.
        "CGL, 1000.00, 35.00, 1060.00",
        "XYZ, 1000.00, 35.00, 1060.00",
    })
    void ratesEveryPolicyType(String type, String base, String tax, String fin) {
        PremiumBreakdown b = calculator.calculate(type);
        assertThat(b.basePremium()).isEqualTo(d(base));
        assertThat(b.territoryPremium()).isEqualTo(d(base));
        assertThat(b.classPremium()).isEqualTo(d(base));
        assertThat(b.modPremium()).isEqualTo(d(base));
        assertThat(b.taxAmount()).isEqualTo(d(tax));
        assertThat(b.surcharge()).isEqualTo(d("25.00"));
        assertThat(b.finalPremium()).isEqualTo(d(fin));
    }

    @Test
    void policyTypeComparisonIsExactLikeAn88Level() {
        assertThat(calculator.calculate("aut").basePremium()).isEqualTo(d("1000.00"));
        assertThat(calculator.calculate("AU").basePremium()).isEqualTo(d("1000.00"));
        assertThat(calculator.calculate("AUT ").basePremium()).isEqualTo(d("850.00"));
        assertThat(calculator.calculate(null).basePremium()).isEqualTo(d("1000.00"));
    }

    @Test
    void taxIsTruncatedNotRounded() {
        // 1.30 x 0.0350 = 0.0455 -> 0.04 (ROUNDED would give 0.05).
        PremiumBreakdown b = calculator.rate(d("1.30"));
        assertThat(b.taxAmount()).isEqualTo(d("0.04"));
        assertThat(b.finalPremium()).isEqualTo(d("26.34"));
        assertThat(Pic.S9_07V99.storeRounded(d("1.30").multiply(PremiumCalculator.TAX_RATE)))
                .isEqualTo(d("0.05"));
    }

    @Test
    void finalPremiumOverflowLosesHighOrderDigits() {
        // 999999999.99 + 34999999.99 (tax truncated into S9(07)V99 -> 4999999.99) + 25.00
        PremiumBreakdown b = calculator.rate(d("999999999.99"));
        assertThat(b.taxAmount()).isEqualTo(d("4999999.99"));
        assertThat(b.finalPremium()).isEqualTo(d("5000024.98"));
    }

    @Test
    void constantsMatchWorkingStorage() {
        assertThat(PremiumCalculator.TAX_RATE).isEqualTo(d("0.0350"));
        assertThat(PremiumCalculator.SURCHARGE).isEqualTo(d("25.00"));
    }
}
