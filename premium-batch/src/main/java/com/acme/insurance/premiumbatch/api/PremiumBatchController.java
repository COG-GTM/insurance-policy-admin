package com.acme.insurance.premiumbatch.api;

import com.acme.insurance.premiumbatch.batch.PremiumBatchService;
import com.acme.insurance.premiumbatch.batch.RunInProgressException;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.http.ProblemDetail;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/premium-batch/runs")
public class PremiumBatchController {

    private final PremiumBatchService service;

    public PremiumBatchController(PremiumBatchService service) {
        this.service = service;
    }

    @PostMapping(produces = MediaType.APPLICATION_JSON_VALUE)
    public BatchRunResult run() throws Exception {
        return service.run();
    }

    @GetMapping(path = "/latest", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<BatchRunResult> latest() {
        return ResponseEntity.of(service.latest());
    }

    @GetMapping(path = "/latest/report", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> latestReport() {
        return ResponseEntity.of(service.latest().map(r -> String.join("\n", r.reportLines())));
    }

    @ExceptionHandler(RunInProgressException.class)
    public ProblemDetail runInProgress(RunInProgressException e) {
        return ProblemDetail.forStatusAndDetail(HttpStatus.CONFLICT, e.getMessage());
    }
}
