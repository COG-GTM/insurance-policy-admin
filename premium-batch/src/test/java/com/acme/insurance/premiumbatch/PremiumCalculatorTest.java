package com.acme.insurance.premiumbatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PremiumCalculatorTest {

    private final PremiumCalculator calculator = new PremiumCalculator();

    @ParameterizedTest(name = "{0} -> base {1}, tax {2}, final {3}")
    @CsvSource({
            "AUT, 850.00,  29.75,  904.75",
            "HOM, 1200.00, 42.00,  1267.00",
            "COM, 5000.00, 175.00, 5200.00",
            "LIF, 400.00,  14.00,  439.00",
            "HLT, 3500.00, 122.50, 3647.50",
            "CGL, 1000.00, 35.00,  1060.00",
            "XYZ, 1000.00, 35.00,  1060.00"
    })
    void basePremiumByPolicyType(String type, String base, String tax, String fin) {
        PremiumCalculation c = calculator.calculate(type);

        assertThat(c.basePremium()).isEqualTo(new BigDecimal(base));
        assertThat(c.modPremium()).isEqualTo(new BigDecimal(base));
        assertThat(c.taxAmount()).isEqualTo(new BigDecimal(tax));
        assertThat(c.surcharge()).isEqualTo(new BigDecimal("25.00"));
        assertThat(c.finalPremium()).isEqualTo(new BigDecimal(fin));
    }

    @Test
    void factorsAreReportedAsOneWithScaleFour() {
        PremiumCalculation c = calculator.calculate("HOM");

        assertThat(c.territoryFactor()).isEqualTo(new BigDecimal("1.0000"));
        assertThat(c.classFactor()).isEqualTo(new BigDecimal("1.0000"));
        assertThat(c.experienceMod()).isEqualTo(new BigDecimal("1.0000"));
    }

    @Test
    void cglFallsThroughToOther() {
        assertThat(PremiumCalculator.basePremium("CGL")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(PremiumCalculator.basePremium("   ")).isEqualTo(new BigDecimal("1000.00"));
        assertThat(PremiumCalculator.basePremium(null)).isEqualTo(new BigDecimal("1000.00"));
    }

    @Test
    void taxIsTruncatedNotRounded() {
        // 999.99 * 0.0350 = 34.99965 -> COBOL truncates to 34.99 (rounding would give 35.00)
        PremiumCalculation c = calculator.calculate(new BigDecimal("999.99"));

        assertThat(c.taxAmount()).isEqualTo(new BigDecimal("34.99"));
        assertThat(c.finalPremium()).isEqualTo(new BigDecimal("1059.98"));
    }

    @Test
    void intermediateComputesTruncateToTwoDecimals() {
        // a base with more precision than S9(09)V99 is cut, then tax 123.45 * 0.0350 = 4.32075 -> 4.32
        PremiumCalculation c = calculator.calculate(new BigDecimal("123.459"));

        assertThat(c.basePremium()).isEqualTo(new BigDecimal("123.45"));
        assertThat(c.modPremium()).isEqualTo(new BigDecimal("123.45"));
        assertThat(c.taxAmount()).isEqualTo(new BigDecimal("4.32"));
        assertThat(c.finalPremium()).isEqualTo(new BigDecimal("152.77"));
    }
}
