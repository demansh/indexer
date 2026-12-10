package com.dem.indexer.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class DiscoveryScheduleMigrationTest {

    private static final OffsetDateTime CHECKED_AT = OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));

    private static Flyway flyway;
    private static JdbcClient jdbcClient;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        DriverManagerDataSource dataSource =
                new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        flyway = Flyway.configure().dataSource(dataSource).target("3").load();
        jdbcClient = JdbcClient.create(dataSource);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void scheduleMigrationRenamesColumnsAndBackfillsRowsOfOneOffRun() {
        // GIVEN the schema of V3 with a pending, a successful and a failed row as left by the one-off run
        flyway.migrate();
        jdbcClient.sql("""
                        insert into index_plan (domain, canonical_url, robots_txt_url, last_clearance_at,
                                                clearance_status, clearance_error)
                        values ('pending.com', null, null, null, null, null),
                               ('success.com', 'https://success.com/', 'https://success.com/robots.txt', :at,
                                'success', null),
                               ('failed.com', 'https://failed.com/', null, :at, 'failed', 'robots_http_404')
                        """).param("at", CHECKED_AT).update();

        // WHEN the remaining migrations are applied
        Flyway.configure()
                .dataSource(flyway.getConfiguration().getDataSource())
                .load()
                .migrate();

        // THEN the columns are renamed and the schedule matches the backfill rules
        Map<String, Map<String, Object>> rows = jdbcClient.sql("""
                        select domain, canonical_url, robots_txt_url, discovery_status, discovery_error,
                               last_discovery_at, next_discovery_at, discovery_failures
                        from index_plan
                        """).query().listOfRows().stream()
                .collect(Collectors.toMap(row -> (String) row.get("domain"), row -> row));
        assertThat(rows.get("pending.com"))
                .containsEntry("discovery_status", null)
                .containsEntry("next_discovery_at", null)
                .containsEntry("discovery_failures", 0);
        assertThat(rows.get("success.com"))
                .containsEntry("discovery_status", "success")
                .containsEntry("canonical_url", "https://success.com/")
                .containsEntry("discovery_failures", 0);
        assertThat(nextDiscoveryAt("success.com")).isEqualTo(CHECKED_AT.plusDays(30));
        assertThat(rows.get("failed.com"))
                .containsEntry("discovery_status", "failed")
                .containsEntry("discovery_error", "robots_http_404")
                .containsEntry("discovery_failures", 1);
        assertThat(nextDiscoveryAt("failed.com")).isEqualTo(CHECKED_AT.plusDays(1));
        assertThat(indexNames()).contains("index_plan_due_idx").doesNotContain("index_plan_pending_idx");
    }

    private static OffsetDateTime nextDiscoveryAt(String domain) {
        return jdbcClient
                .sql("select next_discovery_at from index_plan where domain = :domain")
                .param("domain", domain)
                .query(OffsetDateTime.class)
                .single()
                .withOffsetSameInstant(ZoneOffset.UTC);
    }

    private static List<String> indexNames() {
        return jdbcClient
                .sql("select indexname from pg_indexes where tablename = 'index_plan'")
                .query(String.class)
                .list();
    }
}
