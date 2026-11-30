package com.acme.insurance.premiumbatch;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import org.junit.jupiter.api.Test;

class PremiumReportWriterTest {

    @Test
    void premiumUsesNineIntegerDigitsAndTwoDecimals() {
        assertThat(PremiumReportWriter.premium(new BigDecimal("1267.00"))).isEqualTo("000001267.00");
        assertThat(PremiumReportWriter.premium(new BigDecimal("904.75"))).isEqualTo("000000904.75");
    }

    @Test
    void countsArePic9Of7() {
        assertThat(PremiumReportWriter.count(3)).isEqualTo("0000003");
        assertThat(PremiumReportWriter.count(0)).isEqualTo("0000000");
    }

    @Test
    void picPadsAndTruncatesToLength() {
        assertThat(PremiumReportWriter.pic("AB", 4)).isEqualTo("AB  ");
        assertThat(PremiumReportWriter.pic("ABCDEF", 4)).isEqualTo("ABCD");
    }
}
