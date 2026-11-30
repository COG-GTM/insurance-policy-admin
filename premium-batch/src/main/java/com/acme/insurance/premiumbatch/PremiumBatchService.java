package com.acme.insurance.premiumbatch;

import java.math.BigDecimal;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Port of PREMBAT 3000-PROCESS-POLICIES / 3300-WRITE-PREMIUM-RECORD / 9999-TERMINATE. */
@Service
public class PremiumBatchService {

    private static final Logger log = LoggerFactory.getLogger(PremiumBatchService.class);
    private static final DateTimeFormatter RUN_ID = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss");

    static final String SELECT_ACTIVE_POLICIES = """
            SELECT POLICY_NUMBER, POLICY_TYPE, EFFECTIVE_DATE, EXPIRY_DATE
            FROM ACMEINS.POLICIES
            WHERE POLICY_STATUS = 'AC'
            ORDER BY POLICY_NUMBER""";

    static final String INSERT_PREMIUM = """
            INSERT INTO ACMEINS.PREMIUMS
            (POLICY_NUMBER, COVERAGE_SEQ, TERM_EFFECTIVE_DATE, TERM_EXPIRY_DATE,
             BASE_RATE, TERRITORY_FACTOR, CLASS_FACTOR, EXPERIENCE_MOD, SCHEDULE_MOD,
             DISCOUNT_PCT, SURCHARGE_AMT, TAX_AMT, TOTAL_PREMIUM, INSTALLMENT_CODE,
             CALC_DATE, CALC_BY)
            VALUES (?, 1, ?, ?, ?, 1.0000, 1.0000, 1.0000, 1.0000, 0.00, ?, ?, ?, 'AN', ?, 'PREMBAT')""";

    private final JdbcTemplate jdbc;
    private final PremiumCalculator calculator;
    private final PremiumReportWriter reportWriter;
    private final Clock clock;
    private final AtomicReference<PremiumBatchRun> latest = new AtomicReference<>();

    public PremiumBatchService(JdbcTemplate jdbc, PremiumCalculator calculator,
                               PremiumReportWriter reportWriter, Clock clock) {
        this.jdbc = jdbc;
        this.calculator = calculator;
        this.reportWriter = reportWriter;
        this.clock = clock;
    }

    public synchronized PremiumBatchRun run() {
        LocalDateTime now = LocalDateTime.now(clock);
        LocalDate runDate = now.toLocalDate();

        List<Policy> policies = jdbc.query(SELECT_ACTIVE_POLICIES, (rs, i) -> new Policy(
                rs.getString("POLICY_NUMBER").stripTrailing(),
                rs.getString("POLICY_TYPE").stripTrailing(),
                rs.getDate("EFFECTIVE_DATE"),
                rs.getDate("EXPIRY_DATE")));

        List<PolicyPremiumResult> results = new ArrayList<>();
        int updated = 0;
        int errors = 0;
        BigDecimal total = new BigDecimal("0.00");
        for (Policy p : policies) {
            PremiumCalculation c = calculator.calculate(p.type());
            if (insertPremium(p, c, runDate)) {
                updated++;
            } else {
                errors++;
            }
            results.add(new PolicyPremiumResult(p.number(), p.type(), c.basePremium(),
                    c.territoryFactor(), c.classFactor(), c.experienceMod(),
                    c.taxAmount(), c.surcharge(), c.finalPremium()));
            total = total.add(c.finalPremium());
        }

        int returnCode = errors > 0 ? 4 : 0;
        String status = returnCode == 0 ? PremiumBatchRun.COMPLETED : PremiumBatchRun.COMPLETED_WITH_WARNINGS;
        String report = reportWriter.write(runDate, results, policies.size(), updated, errors);
        PremiumBatchRun run = new PremiumBatchRun("PREMBAT-" + now.format(RUN_ID), runDate, status,
                returnCode, policies.size(), updated, errors, total, List.copyOf(results), report);
        latest.set(run);
        log.info("PREMBAT run {} read={} updated={} errors={} rc={}",
                run.runId(), run.policiesRead(), updated, errors, returnCode);
        return run;
    }

    public Optional<PremiumBatchRun> latest() {
        return Optional.ofNullable(latest.get());
    }

    private boolean insertPremium(Policy p, PremiumCalculation c, LocalDate runDate) {
        try {
            jdbc.update(INSERT_PREMIUM, p.number(), p.effectiveDate(), p.expiryDate(),
                    c.basePremium(), c.surcharge(), c.taxAmount(), c.finalPremium(), Date.valueOf(runDate));
            return true;
        } catch (DataAccessException e) {
            log.warn("PREMIUMS insert failed for {}: {}", p.number(), e.getMostSpecificCause().getMessage());
            return false;
        }
    }

    private record Policy(String number, String type, Date effectiveDate, Date expiryDate) {
    }
}
