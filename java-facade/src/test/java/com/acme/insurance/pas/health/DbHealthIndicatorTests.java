package com.acme.insurance.pas.health;

import org.apache.tomcat.jdbc.pool.DataSource;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.Status;
import org.springframework.boot.jdbc.metadata.DataSourcePoolMetadataProvider;
import org.springframework.boot.jdbc.metadata.TomcatDataSourcePoolMetadata;

import static org.assertj.core.api.Assertions.assertThat;

/** Like Spring Boot 1.x, the db check runs the pool's validation query before the driver default. */
public class DbHealthIndicatorTests {

    private final DataSource dataSource = new DataSource();

    @AfterEach
    public void close() {
        dataSource.close();
    }

    private DbHealthIndicator indicator() {
        dataSource.setDriverClassName("org.h2.Driver");
        dataSource.setUrl("jdbc:h2:mem:dbhealth;MODE=DB2");
        StaticListableBeanFactory beans = new StaticListableBeanFactory();
        beans.addBean("tomcat", (DataSourcePoolMetadataProvider) ds ->
                ds instanceof DataSource tomcat ? new TomcatDataSourcePoolMetadata(tomcat) : null);
        return new DbHealthIndicator(dataSource, beans.getBeanProvider(DataSourcePoolMetadataProvider.class));
    }

    @Test
    public void usesPoolValidationQuery() {
        dataSource.setValidationQuery("SELECT 42 FROM SYSIBM.SYSDUMMY1");
        Health health = indicator().health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("database", "H2").containsEntry("hello", 42);
    }

    @Test
    public void fallsBackToDriverValidationQuery() {
        Health health = indicator().health();
        assertThat(health.getStatus()).isEqualTo(Status.UP);
        assertThat(health.getDetails()).containsEntry("database", "H2").containsEntry("hello", 1);
    }
}
