package com.dem.indexer.db;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;
import org.testcontainers.utility.DockerImageName;

class SiteRobotsMigrationTest {

    private static final PostgreSQLContainer POSTGRES = new PostgreSQLContainer(DockerImageName.parse("postgres:18"));

    private static DriverManagerDataSource dataSource;
    private static JdbcClient jdbcClient;

    @BeforeAll
    static void startDatabase() {
        POSTGRES.start();
        dataSource = new DriverManagerDataSource(POSTGRES.getJdbcUrl(), POSTGRES.getUsername(), POSTGRES.getPassword());
        jdbcClient = JdbcClient.create(dataSource);
    }

    @AfterAll
    static void stopDatabase() {
        POSTGRES.stop();
    }

    @Test
    void robotsMigrationAppliesOnTopOfExistingSitesAndSitemaps() {
        // GIVEN the schema of V5 with existing sites and a sitemap
        Flyway.configure().dataSource(dataSource).target("5").load().migrate();
        jdbcClient
                .sql("insert into index_plan (domain) values ('a.com'), ('b.com')")
                .update();
        jdbcClient.sql("""
                        insert into site_sitemap (index_plan_id, url, source, kind)
                        select id, 'https://a.com/sitemap.xml', 'robots', 'urlset' from index_plan where domain = 'a.com'
                        """).update();

        // WHEN the remaining migrations are applied
        Flyway.configure().dataSource(dataSource).load().migrate();

        // THEN the sites and sitemaps are kept and robots.txt can be stored for an existing site
        assertThat(count("index_plan")).isEqualTo(2);
        assertThat(count("site_sitemap")).isEqualTo(1);
        int inserted = jdbcClient.sql("""
                        insert into site_robots (index_plan_id, url, http_status, body, content_hash, fetched_at, changed_at)
                        select id, 'https://a.com/robots.txt', 200, 'User-agent: *', 'abc', now(), now()
                        from index_plan where domain = 'a.com'
                        """).update();
        assertThat(inserted).isEqualTo(1);
        assertThat(indexNames()).containsExactly("site_robots_pkey");
    }

    private static long count(String table) {
        return jdbcClient.sql("select count(*) from " + table).query(Long.class).single();
    }

    private static List<String> indexNames() {
        return jdbcClient
                .sql("select indexname from pg_indexes where tablename = 'site_robots'")
                .query(String.class)
                .list();
    }
}
