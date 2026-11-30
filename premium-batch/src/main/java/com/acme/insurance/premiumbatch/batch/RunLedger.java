package com.acme.insurance.premiumbatch.batch;

import java.time.LocalDate;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.stereotype.Component;

/** In-flight runs keyed by the runKey job parameter, so step-scoped beans share one accumulator. */
@Component
public class RunLedger {

    private final Map<String, RunAccumulator> runs = new ConcurrentHashMap<>();

    public RunAccumulator open(String runKey, LocalDate runDate) {
        RunAccumulator acc = new RunAccumulator(runDate);
        runs.put(runKey, acc);
        return acc;
    }

    public RunAccumulator get(String runKey) {
        RunAccumulator acc = runs.get(runKey);
        if (acc == null) {
            throw new IllegalStateException("No open premium batch run " + runKey);
        }
        return acc;
    }

    public void close(String runKey) {
        runs.remove(runKey);
    }
}
