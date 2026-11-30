package com.acme.insurance.pas.health;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.stereotype.Component;

import java.io.File;

/** Disk space check with the Spring Boot 1.x details: total, free, threshold (bytes). */
@Component("diskSpaceHealthIndicator")
public class DiskSpaceHealthIndicator extends AbstractHealthIndicator {

    private final File path;
    private final long threshold;

    public DiskSpaceHealthIndicator(
            @Value("${management.health.diskspace.path:.}") File path,
            @Value("${management.health.diskspace.threshold-bytes:10485760}") long threshold) {
        super("DiskSpace health check failed");
        this.path = path;
        this.threshold = threshold;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        long free = path.getUsableSpace();
        if (free >= threshold) {
            builder.up();
        } else {
            builder.down();
        }
        builder.withDetail("total", path.getTotalSpace())
                .withDetail("free", free)
                .withDetail("threshold", threshold);
    }
}
