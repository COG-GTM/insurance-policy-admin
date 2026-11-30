package com.acme.insurance.premiumbatch.batch;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.time.Clock;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;
import org.springframework.batch.core.Job;
import org.springframework.batch.core.JobParameters;
import org.springframework.batch.core.launch.JobLauncher;

class PremiumBatchServiceConcurrencyTest {

    @Test
    void overlappingRunIsRejectedInsteadOfQueued() throws Exception {
        CountDownLatch started = new CountDownLatch(1);
        CountDownLatch release = new CountDownLatch(1);
        JobLauncher launcher = mock(JobLauncher.class);
        when(launcher.run(any(Job.class), any(JobParameters.class))).thenAnswer(inv -> {
            started.countDown();
            release.await(5, TimeUnit.SECONDS);
            throw new IllegalStateException("stop");
        });
        PremiumBatchService service =
                new PremiumBatchService(launcher, mock(Job.class), new RunLedger(), Clock.systemUTC());

        CompletableFuture<Void> first = CompletableFuture.runAsync(() -> {
            try {
                service.run();
            } catch (Exception ignored) {
                // the first run's own outcome is irrelevant here
            }
        });
        started.await(5, TimeUnit.SECONDS);
        try {
            assertThatThrownBy(service::run).isInstanceOf(RunInProgressException.class);
        } finally {
            release.countDown();
            first.get(5, TimeUnit.SECONDS);
        }
    }
}
