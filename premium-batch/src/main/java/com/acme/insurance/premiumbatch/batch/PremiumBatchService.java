package com.acme.insurance.premiumbatch.batch;

import com.acme.insurance.premiumbatch.api.BatchRunResult;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicReference;
import java.util.concurrent.locks.ReentrantLock;
import org.springframework.batch.core.BatchStatus;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobExecution;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.JobParametersBuilder;
import org.springframework.batch.core.launch.JobLauncher;
import org.springframework.stereotype.Service;

/** Runs the PREMBAT job synchronously and keeps the latest BatchRunResult in memory. */
@Service
public class PremiumBatchService {

    private final JobLauncher jobLauncher;
    private final Job premiumBatchJob;
    private final RunLedger ledger;
    private final Clock clock;
    private final AtomicReference<BatchRunResult> latest = new AtomicReference<>();
    private final ReentrantLock runLock = new ReentrantLock();

    public PremiumBatchService(JobLauncher jobLauncher, Job premiumBatchJob, RunLedger ledger, Clock clock) {
        this.jobLauncher = jobLauncher;
        this.premiumBatchJob = premiumBatchJob;
        this.ledger = ledger;
        this.clock = clock;
    }

    public BatchRunResult run() throws Exception {
        if (!runLock.tryLock()) {
            throw new RunInProgressException();
        }
        try {
            return runExclusively();
        } finally {
            runLock.unlock();
        }
    }

    private BatchRunResult runExclusively() throws Exception {
        Instant startedAt = clock.instant();
        LocalDate runDate = LocalDate.ofInstant(startedAt, clock.getZone());
        String runKey = UUID.randomUUID().toString();
        RunAccumulator run = ledger.open(runKey, runDate);
        try {
            JobParameters params = new JobParametersBuilder()
                    .addString(PremiumBatchJobConfig.RUN_KEY, runKey)
                    .addLocalDate("runDate", runDate)
                    .toJobParameters();
            JobExecution execution = jobLauncher.run(premiumBatchJob, params);
            if (execution.getStatus() != BatchStatus.COMPLETED) {
                throw new IllegalStateException("PREMBAT job " + execution.getId() + " ended "
                        + execution.getStatus() + ": " + execution.getAllFailureExceptions());
            }
            BatchRunResult result = run.toResult(String.valueOf(execution.getId()), startedAt, clock.instant());
            latest.set(result);
            return result;
        } finally {
            ledger.close(runKey);
        }
    }

    public Optional<BatchRunResult> latest() {
        return Optional.ofNullable(latest.get());
    }
}
