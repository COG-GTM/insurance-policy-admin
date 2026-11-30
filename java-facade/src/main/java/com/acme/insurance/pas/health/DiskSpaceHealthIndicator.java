package com.acme.insurance.pas.health;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;
import org.springframework.util.unit.DataSize;

import java.io.File;

/** Disk space check with the Spring Boot 1.x details: total, free, threshold (bytes). */
@Component("diskSpaceHealthIndicator")
@ConditionalOnProperty(name = "management.health.diskspace.enabled", matchIfMissing = true)
public class DiskSpaceHealthIndicator extends AbstractHealthIndicator {

    private final File path;
    private final long threshold;

    public DiskSpaceHealthIndicator(
            @Value("${management.health.diskspace.path:.}") File path,
            @Value("${management.health.diskspace.threshold:10MB}") DataSize threshold) {
        super("DiskSpace health check failed");
        this.path = path;
        this.threshold = threshold.toBytes();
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
