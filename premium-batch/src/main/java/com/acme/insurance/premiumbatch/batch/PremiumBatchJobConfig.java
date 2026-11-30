package com.acme.insurance.premiumbatch.batch;

import com.acme.insurance.premiumbatch.calc.PremiumCalculator;
import com.acme.insurance.premiumbatch.report.PremiumReport;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import javax.sql.DataSource;
import org.springframework.batch.core.ItemReadListener;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.Step;
import org.springframework.batch.core.configuration.annotation.StepScope;
import org.springframework.batch.core.job.builder.JobBuilder;
import org.springframework.batch.core.repository.JobRepository;
import org.springframework.batch.core.step.builder.StepBuilder;
import org.springframework.batch.core.step.tasklet.Tasklet;
import org.springframework.batch.item.database.JdbcCursorItemReader;
import org.springframework.batch.item.database.builder.JdbcCursorItemReaderBuilder;
import org.springframework.batch.repeat.RepeatStatus;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;

/**
 * PREMBAT as a Spring Batch job: step 3000-PROCESS-POLICIES (POL_CURSOR reader ->
 * PremiumCalculator -> PREMIUMS writer) then 4000-WRITE-SUMMARY (PREMRPT report emitter).
 * 2000-LOAD-RATING-TABLES is not ported: PREMBAT opens and closes TERR_CURSOR without using it.
 */
@Configuration
public class PremiumBatchJobConfig {

    public static final String JOB_NAME = "PREMBAT";
    public static final String RUN_KEY = "runKey";

    private static final String POL_CURSOR = """
            SELECT POLICY_NUMBER, POLICY_TYPE,
                   TOTAL_PREMIUM, DEDUCTIBLE,
                   COVERAGE_LIMIT,
                   EFFECTIVE_DATE, EXPIRY_DATE
              FROM ACMEINS.POLICIES
             WHERE POLICY_STATUS = 'AC'
             ORDER BY POLICY_NUMBER""";

    @Bean
    Job premiumBatchJob(JobRepository jobRepository, Step processPolicies, Step writeSummary) {
        return new JobBuilder(JOB_NAME, jobRepository)
                .start(processPolicies)
                .next(writeSummary)
                .build();
    }

    @Bean
    Step processPolicies(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            JdbcCursorItemReader<PolicyRow> activePolicyReader, PremiumCalculator premiumCalculator,
            PremiumsWriter premiumsWriter) {
        return new StepBuilder("3000-PROCESS-POLICIES", jobRepository)
                .<PolicyRow, RatedPolicy>chunk(100, transactionManager)
                .reader(activePolicyReader)
                .processor(premiumCalculator)
                .writer(premiumsWriter)
                .listener((ItemReadListener<PolicyRow>) premiumsWriter)
                .build();
    }

    @Bean
    Step writeSummary(JobRepository jobRepository, PlatformTransactionManager transactionManager,
            Tasklet premiumReportEmitter) {
        return new StepBuilder("4000-WRITE-SUMMARY", jobRepository)
                .tasklet(premiumReportEmitter, transactionManager)
                .build();
    }

    @Bean
    @StepScope
    JdbcCursorItemReader<PolicyRow> activePolicyReader(DataSource dataSource) {
        return new JdbcCursorItemReaderBuilder<PolicyRow>()
                .name("POL_CURSOR")
                .dataSource(dataSource)
                .sql(POL_CURSOR)
                .rowMapper((rs, i) -> new PolicyRow(
                        rs.getString("POLICY_NUMBER").stripTrailing(),
                        rs.getString("POLICY_TYPE").stripTrailing(),
                        rs.getBigDecimal("TOTAL_PREMIUM"),
                        rs.getBigDecimal("DEDUCTIBLE"),
                        rs.getBigDecimal("COVERAGE_LIMIT"),
                        rs.getObject("EFFECTIVE_DATE", LocalDate.class),
                        rs.getObject("EXPIRY_DATE", LocalDate.class)))
                .build();
    }

    @Bean
    @StepScope
    PremiumsWriter premiumsWriter(@Value("#{jobParameters['runKey']}") String runKey, RunLedger ledger,
            JdbcTemplate jdbcTemplate, PlatformTransactionManager transactionManager) {
        return new PremiumsWriter(ledger.get(runKey), jdbcTemplate, transactionManager);
    }

    /** 1000-INITIALIZE header, one 3300 detail line per policy, then 4000-WRITE-SUMMARY. */
    @Bean
    @StepScope
    Tasklet premiumReportEmitter(@Value("#{jobParameters['runKey']}") String runKey, RunLedger ledger) {
        return (contribution, chunkContext) -> {
            RunAccumulator run = ledger.get(runKey);
            List<String> lines = new ArrayList<>();
            lines.add(PremiumReport.header(run.runDate()));
            lines.add(PremiumReport.separator());
            run.results().forEach(r -> lines.add(PremiumReport.detail(r.policyNumber(), r.finalPremium())));
            lines.add(PremiumReport.summaryRule());
            lines.addAll(PremiumReport.summary(run.policiesRead(), run.policiesUpdated(), run.policiesError()));
            run.reportLines(lines);
            return RepeatStatus.FINISHED;
        };
    }
}
