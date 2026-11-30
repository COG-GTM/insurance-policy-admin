package com.acme.insurance.premiumbatch;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import org.springframework.stereotype.Component;

/** PREMRPT (LRECL=132, RECFM=FB) as written by PREMBAT 1000/3300/4000 paragraphs. */
@Component
public class PremiumReportWriter {

    static final int LRECL = 132;
    private static final DateTimeFormatter YYYYMMDD = DateTimeFormatter.BASIC_ISO_DATE;

    public String write(LocalDate runDate, List<PolicyPremiumResult> results,
                        int read, int updated, int errors) {
        List<String> lines = new ArrayList<>();
        lines.add("ACME INSURANCE - PREMIUM BATCH CALCULATION RUN DATE: " + runDate.format(YYYYMMDD));
        lines.add("-".repeat(LRECL));
        for (PolicyPremiumResult r : results) {
            lines.add(pic(r.policyNumber(), 12) + " PREMIUM: " + premium(r.finalPremium()));
        }
        lines.add("=".repeat(LRECL));
        lines.add("TOTAL POLICIES READ:    " + count(read));
        lines.add("TOTAL POLICIES UPDATED: " + count(updated));
        lines.add("TOTAL ERRORS:           " + count(errors));

        StringBuilder out = new StringBuilder();
        for (String line : lines) {
            out.append(pic(line, LRECL)).append('\n');
        }
        return out.toString();
    }

    /** Display form of S9(09)V99 with an explicit decimal point, e.g. 000001267.00. */
    static String premium(BigDecimal value) {
        return String.format(Locale.ROOT, "%012.2f", value);
    }

    /** PIC 9(07). */
    static String count(int value) {
        return String.format(Locale.ROOT, "%07d", value);
    }

    /** PIC X(n): right-pad with spaces, truncate on the right. */
    static String pic(String value, int length) {
        String v = value == null ? "" : value;
        return v.length() >= length ? v.substring(0, length) : v + " ".repeat(length - v.length());
    }
}
