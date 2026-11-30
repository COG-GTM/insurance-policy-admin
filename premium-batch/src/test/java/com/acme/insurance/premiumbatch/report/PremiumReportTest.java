package com.acme.insurance.premiumbatch.report;

import static org.assertj.core.api.Assertions.assertThat;

import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

/** PREMRPT record layout (RECFM=FB, LRECL=132). */
class PremiumReportTest {

    @Test
    void headerCarriesRunDateAsYyyymmdd() {
        String line = PremiumReport.header(LocalDate.of(2026, 11, 30));
        assertThat(line).hasSize(132)
                .startsWith("ACME INSURANCE - PREMIUM BATCH CALCULATION RUN DATE: 20261130 ")
                .endsWith(" ");
    }

    @Test
    void separatorsFillTheRecord() {
        assertThat(PremiumReport.separator()).isEqualTo("-".repeat(132));
        assertThat(PremiumReport.summaryRule()).isEqualTo("=".repeat(132));
    }

    /*
     * Legacy defect: PREMBAT STRINGs WS-FINAL-PREMIUM, a COMP-3 field, so on GnuCOBOL the raw
     * packed bytes (e.g. x'00000126700C') land in the report and IBM Enterprise COBOL rejects
     * the operand outright. The port renders the intended PIC 9(09)V99 value with an explicit
     * decimal point instead, as fixed by the BatchRunResult contract.
     */
    @Test
    void detailLineShowsPolicyAndPremiumAsNineDotTwo() {
        assertThat(PremiumReport.detail("POL-00000002", new BigDecimal("904.75")))
                .hasSize(132)
                .startsWith("POL-00000002 PREMIUM: 000000904.75 ");
    }

    @Test
    void detailLinePadsOrTruncatesPolicyNumberToPicX12() {
        assertThat(PremiumReport.detail("P1", new BigDecimal("1.5")))
                .startsWith("P1           PREMIUM: 000000001.50");
        assertThat(PremiumReport.detail("POL-0000000123", new BigDecimal("1")))
                .startsWith("POL-00000001 PREMIUM: 000000001.00");
    }

    @Test
    void countersAreSevenDigitZeroPadded() {
        assertThat(PremiumReport.summary(3, 2, 1)).containsExactly(
                String.format("%-132s", "TOTAL POLICIES READ:    0000003"),
                String.format("%-132s", "TOTAL POLICIES UPDATED: 0000002"),
                String.format("%-132s", "TOTAL ERRORS:           0000001"));
    }

    @Test
    void counterOverflowKeepsLowOrderSevenDigits() {
        assertThat(PremiumReport.summary(12_345_678, 0, 0).get(0))
                .startsWith("TOTAL POLICIES READ:    2345678 ");
    }

    @Test
    void recordIsTruncatedAtLrecl() {
        assertThat(PremiumReport.record("x".repeat(200))).hasSize(132);
        assertThat(PremiumReport.record("")).isEqualTo(" ".repeat(132));
    }
}
