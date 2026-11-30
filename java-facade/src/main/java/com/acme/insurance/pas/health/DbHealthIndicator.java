package com.acme.insurance.pas.health;

import org.springframework.boot.actuate.health.AbstractHealthIndicator;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.jdbc.DatabaseDriver;
import org.springframework.dao.support.DataAccessUtils;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.SingleColumnRowMapper;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

/** Database check with the Spring Boot 1.x details: {"database": product, "hello": result}. */
@Component("dbHealthIndicator")
public class DbHealthIndicator extends AbstractHealthIndicator {

    private final JdbcTemplate jdbcTemplate;

    public DbHealthIndicator(JdbcTemplate jdbcTemplate) {
        super("DataSource health check failed");
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    protected void doHealthCheck(Health.Builder builder) {
        String product = jdbcTemplate.execute(
                (ConnectionCallback<String>) c -> c.getMetaData().getDatabaseProductName());
        builder.up().withDetail("database", product);
        String query = DatabaseDriver.fromProductName(product).getValidationQuery();
        if (StringUtils.hasText(query)) {
            Object result = DataAccessUtils.requiredSingleResult(
                    jdbcTemplate.query(query, new SingleColumnRowMapper<>()));
            builder.withDetail("hello", result);
        }
    }
}
