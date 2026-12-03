package com.finflow.transaction_service.lab;

import org.flywaydb.core.Flyway;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;

/**
 * Migrates the {@code lab} schema from {@code db/lab}, with its own history
 * table, so lab tables never share version numbers with production
 * migrations ({@code db/migration}).
 *
 * <p>This runs Flyway directly instead of declaring a second {@link Flyway}
 * bean: a Flyway bean in the context would switch off Spring Boot's own
 * Flyway auto-configuration for the production schema.
 */
@LabOnly
@Component
public class LabSchema {

    public static final String SCHEMA = "lab";

    public LabSchema(DataSource dataSource) {
        Flyway.configure()
                .dataSource(dataSource)
                .schemas(SCHEMA)
                .defaultSchema(SCHEMA)
                .table("lab_schema_history")
                .locations("classpath:db/lab")
                .load()
                .migrate();
    }
}
