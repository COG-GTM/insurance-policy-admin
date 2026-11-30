package com.acme.insurance.pas.health;

import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.jdbc.DatabaseDriver;
import org.springframework.boot.jdbc.metadata.CompositeDataSourcePoolMetadataProvider;
import org.springframework.boot.jdbc.metadata.DataSourcePoolMetadata;
import org.springframework.boot.jdbc.metadata.DataSourcePoolMetadataProvider;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SingleColumnRowMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import javax.sql.DataSource;

/**
 * Database check with the Spring Boot 1.x details: {"database": product, "hello": result}.
 * Like Boot 1.x, runs the pool's validation query, falling back to the driver default.
 */
@Component("dbHealthIndicator")
@ConditionalOnProperty(name = "management.health.db.enabled", matchIfMissing = true)
public class DbHealthIndicator extends AbstractHealthIndicator {

    private final JdbcTemplate jdbcTemplate;
    private final String poolValidationQuery;

    public DbHealthIndicator(DataSource dataSource,
                             ObjectProvider<DataSourcePoolMetadataProvider> metadataProviders) {
        super("DataSource health check failed");
        this.jdbcTemplate = new JdbcTemplate(dataSource);
        DataSourcePoolMetadata metadata = new CompositeDataSourcePoolMetadataProvider(
                metadataProviders.orderedStream().toList()).getDataSourcePoolMetadata(dataSource);
        this.poolValidationQuery = metadata != null ? metadata.getValidationQuery() : null;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        String product = jdbcTemplate.execute(
                (ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
        builder.up().withDetail("database", product);
        String query = StringUtils.hasText(poolValidationQuery)
                ? poolValidationQuery
                : DatabaseDriver.fromProductName(product).getValidationQuery();
        if (StringUtils.hasText(query)) {
            Object result = DataAccessUtils.requiredSingleResult(
                    jdbcTemplate.query(query, new SingleColumnRowMapper<>()));
            builder.withDetail("hello", result);
        }
    }
}
