package com.dem.indexer.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import java.util.List;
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
    void publicSchemaHasIndexPlanAndSiteTablesAfterStartup() {
        // GIVEN an application started against an empty database
        // WHEN the tables of the public schema are listed
        List<String> tableNames = jdbcClient
                .sql("select table_name from information_schema.tables where table_schema = 'public'")
                .query(String.class)
                .list();

        // THEN the table created by V1 has been dropped by V2, V3 has created index_plan, V5 site_sitemap and V6
        // site_robots
        assertThat(tableNames)
                .containsExactlyInAnyOrder("flyway_schema_history", "index_plan", "site_sitemap", "site_robots");
    }

    @Test
    void allMigrationsAreRecordedInSchemaHistory() {
        // GIVEN an application started against an empty database
        // WHEN the successful versions are read from the schema history
        List<String> appliedVersions = jdbcClient
                .sql("select version from flyway_schema_history where success order by installed_rank")
                .query(String.class)
                .list();

        // THEN V1 to V6 are recorded as successfully applied
        assertThat(appliedVersions).containsExactly("1", "2", "3", "4", "5", "6");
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
