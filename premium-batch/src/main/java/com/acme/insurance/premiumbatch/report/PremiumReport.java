package com.acme.insurance.premiumbatch.report;

import com.acme.insurance.premiumbatch.calc.Pic;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.List;

/**
 * PREMRPT records (RECFM=FB, LRECL=132) written by 1000-INITIALIZE, 3300-WRITE-PREMIUM-RECORD
 * and 4000-WRITE-SUMMARY. Each record is a 132-byte WS-REPORT-LINE: built with MOVE SPACES +
 * STRING ... DELIMITED BY SIZE, so text is right-padded and anything past column 132 is lost.
 */
public final class PremiumReport {

    public static final int RECORD_LENGTH = 132;
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;

    private PremiumReport() {
    }

    public static String record(String text) {
        String s = text.length() > RECORD_LENGTH ? text.substring(0, RECORD_LENGTH) : text;
        return s + " ".repeat(RECORD_LENGTH - s.length());
    }

    public static String header(LocalDate runDate) {
        return record("ACME INSURANCE - PREMIUM BATCH CALCULATION RUN DATE: " + runDate.format(YYYYMMDD));
    }

    public static String separator() {
        return "-".repeat(RECORD_LENGTH);
    }

    /**
     * {@code POLICY-NUMBER ' PREMIUM: ' WS-FINAL-PREMIUM}. PREMBAT STRINGs the COMP-3 field
     * directly (a legacy defect: raw packed bytes on GnuCOBOL, rejected by Enterprise COBOL);
     * the port renders the intended PIC 9(09)V99 value with an explicit point, per the contract.
     */
    public static String detail(String policyNumber, BigDecimal finalPremium) {
        return record(picX(policyNumber, 12) + " PREMIUM: " + nineDotTwo(finalPremium));
    }

    public static String summaryRule() {
        return "=".repeat(RECORD_LENGTH);
    }

    public static List<String> summary(long read, long updated, long errors) {
        return List.of(
                record("TOTAL POLICIES READ:    " + counter(read)),
                record("TOTAL POLICIES UPDATED: " + counter(updated)),
                record("TOTAL ERRORS:           " + counter(errors)));
    }

    private static String picX(String value, int length) {
        String v = value == null ? "" : value;
        return v.length() >= length ? v.substring(0, length) : v + " ".repeat(length - v.length());
    }

    private static String nineDotTwo(BigDecimal amount) {
        BigDecimal v = Pic.U9_09V99.store(amount);
        String digits = v.movePointRight(2).toBigIntegerExact().toString();
        String padded = "0".repeat(11 - digits.length()) + digits;
        return padded.substring(0, 9) + "." + padded.substring(9);
    }

    private static String counter(long value) {
        String digits = Pic.U9_07.store(BigDecimal.valueOf(value)).toBigIntegerExact().toString();
        return "0".repeat(7 - digits.length()) + digits;
    }
}
