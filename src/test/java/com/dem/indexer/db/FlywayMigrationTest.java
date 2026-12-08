package com.dem.indexer.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.output.MigrateResult;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class FlywayMigrationTest {

    @Autowired
    private JdbcClient jdbcClient;

    @Autowired
    private Flyway flyway;

    @Test
    void placeholderTableExistsAfterStartup() {
        // GIVEN an application started against an empty database
        // WHEN the public schema is inspected
        boolean exists = jdbcClient
                .sql("select to_regclass('public.placeholder') is not null")
                .query(Boolean.class)
                .single();

        // THEN the placeholder table has been created by the migrations
        assertThat(exists).isTrue();
    }

    @Test
    void firstMigrationIsRecordedInSchemaHistory() {
        // GIVEN an application started against an empty database
        // WHEN the schema history is read
        Boolean isFirstMigrationSuccessful = jdbcClient
                .sql("select success from flyway_schema_history where version = '1'")
                .query(Boolean.class)
                .single();

        // THEN V1 is recorded as successfully applied
        assertThat(isFirstMigrationSuccessful).isTrue();
    }

    @Test
    void repeatedMigrationAppliesNothing() {
        // GIVEN a database already migrated on startup
        // WHEN migrations are run again
        MigrateResult result = flyway.migrate();

        // THEN no migration is re-applied
        assertThat(result.migrationsExecuted).isZero();
    }
}
