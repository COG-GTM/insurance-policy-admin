package com.acme.insurance.premiumbatch;

import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
    public PremiumBatchRun run() {
        return service.run();
    }

    @GetMapping(path = "/latest", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<PremiumBatchRun> latest() {
        return ResponseEntity.of(service.latest());
    }

    @GetMapping(path = "/latest/report")
    public ResponseEntity<String> latestReport() {
        return service.latest()
                .map(run -> ResponseEntity.ok().contentType(MediaType.TEXT_PLAIN).body(run.report()))
                .orElseGet(() -> ResponseEntity.notFound().build());
    }
}
