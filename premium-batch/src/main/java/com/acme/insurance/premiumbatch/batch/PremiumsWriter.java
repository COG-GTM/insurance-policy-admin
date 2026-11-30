package com.acme.insurance.premiumbatch.batch;

import com.acme.insurance.premiumbatch.api.PolicyError;
import com.acme.insurance.premiumbatch.api.PolicyPremiumResult;
import com.acme.insurance.premiumbatch.calc.Pic;
import com.acme.insurance.premiumbatch.calc.PremiumBreakdown;
import java.sql.SQLException;
import org.springframework.batch.core.ItemReadListener;
import org.springframework.batch.item.Chunk;
import org.springframework.batch.item.ItemWriter;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Port of 3300-WRITE-PREMIUM-RECORD: one ACMEINS.PREMIUMS row per policy. A failed insert is
 * counted (WS-POLICIES-ERROR) instead of failing the job; each policy runs in a nested
 * transaction (savepoint) so one failure does not roll back the others in the chunk.
 *
 * <p>Re-runs: before inserting, PREMBAT's own row for the same key (policy, coverage 1, term
 * effective date) is deleted, so running the batch again recalculates instead of clashing on
 * PK_PREMIUMS. Rows written by any other program (CALC_BY other than PREMBAT) are never deleted
 * and still surface as insert errors.
 */
public class PremiumsWriter implements ItemWriter<RatedPolicy>, ItemReadListener<PolicyRow> {

    static final String CALC_BY = "PREMBAT";
    static final String INSTALLMENT_CODE = "AN";
    static final int COVERAGE_SEQ = 1;

    private static final String DELETE_PREVIOUS_RUN = """
            DELETE FROM ACMEINS.PREMIUMS
             WHERE POLICY_NUMBER = ? AND COVERAGE_SEQ = ? AND TERM_EFFECTIVE_DATE = ?
               AND RTRIM(CALC_BY) = ?""";

    private static final String INSERT_PREMIUM = """
            INSERT INTO ACMEINS.PREMIUMS
                (POLICY_NUMBER, COVERAGE_SEQ,
                 TERM_EFFECTIVE_DATE, TERM_EXPIRY_DATE,
                 BASE_RATE, TERRITORY_FACTOR, CLASS_FACTOR,
                 EXPERIENCE_MOD, SCHEDULE_MOD,
                 DISCOUNT_PCT, SURCHARGE_AMT, TAX_AMT,
                 TOTAL_PREMIUM, INSTALLMENT_CODE,
                 CALC_DATE, CALC_BY)
            VALUES (?, ?, ?, ?, ?, 1.0000, 1.0000, 1.0000, 1.0000, 0.00, ?, ?, ?, 'AN', ?, ?)""";

    private final RunAccumulator run;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate perPolicy;

    public PremiumsWriter(RunAccumulator run, JdbcTemplate jdbc, PlatformTransactionManager transactionManager) {
        this.run = run;
        this.jdbc = jdbc;
        this.perPolicy = new TransactionTemplate(transactionManager);
        this.perPolicy.setPropagationBehavior(TransactionDefinition.PROPAGATION_NESTED);
    }

    @Override
    public void afterRead(PolicyRow item) {
        run.policyRead();
    }

    @Override
    public void write(Chunk<? extends RatedPolicy> chunk) {
        for (RatedPolicy rated : chunk) {
            PolicyRow p = rated.policy();
            PremiumBreakdown prem = rated.premium();
            try {
                perPolicy.executeWithoutResult(tx -> {
                    jdbc.update(DELETE_PREVIOUS_RUN, p.policyNumber(), COVERAGE_SEQ, p.effectiveDate(), CALC_BY);
                    jdbc.update(INSERT_PREMIUM,
                            p.policyNumber(), COVERAGE_SEQ,
                            p.effectiveDate(), p.expiryDate(),
                            Pic.S9_07V9999.store(prem.basePremium()),
                            prem.surcharge(), prem.taxAmount(),
                            prem.finalPremium(),
                            run.runDate(), CALC_BY);
                });
                run.updated(result(rated, PolicyPremiumResult.Status.UPDATED));
            } catch (DataAccessException e) {
                run.failed(result(rated, PolicyPremiumResult.Status.ERROR), error(p, e));
            }
        }
    }

    private PolicyPremiumResult result(RatedPolicy rated, PolicyPremiumResult.Status status) {
        PolicyRow p = rated.policy();
        PremiumBreakdown prem = rated.premium();
        return new PolicyPremiumResult(
                p.policyNumber(),
                p.policyType(),
                COVERAGE_SEQ,
                p.effectiveDate(),
                p.expiryDate(),
                prem.basePremium(),
                PolicyPremiumResult.UNIT_FACTOR,
                PolicyPremiumResult.UNIT_FACTOR,
                PolicyPremiumResult.UNIT_FACTOR,
                PolicyPremiumResult.UNIT_FACTOR,
                PolicyPremiumResult.NO_DISCOUNT,
                prem.taxAmount(),
                prem.surcharge(),
                prem.finalPremium(),
                INSTALLMENT_CODE,
                run.runDate(),
                CALC_BY,
                status);
    }

    private static PolicyError error(PolicyRow p, DataAccessException e) {
        Throwable cause = e.getMostSpecificCause();
        String sqlState = cause instanceof SQLException sql ? sql.getSQLState() : null;
        String message = cause.getMessage() == null ? cause.getClass().getSimpleName() : cause.getMessage();
        int eol = message.indexOf('\n');
        if (eol > 0) {
            message = message.substring(0, eol);
        }
        return new PolicyError(p.policyNumber(), sqlState, "PREMIUMS insert failed: " + message.strip());
    }
}
