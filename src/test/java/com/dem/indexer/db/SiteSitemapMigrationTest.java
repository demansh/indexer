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

class SiteSitemapMigrationTest {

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
    void sitemapMigrationAppliesOnTopOfExistingSites() {
        // GIVEN the schema of V4 with existing sites
        Flyway.configure().dataSource(dataSource).target("4").load().migrate();
        jdbcClient
                .sql("insert into index_plan (domain) values ('a.com'), ('b.com')")
                .update();

        // WHEN the remaining migrations are applied
        Flyway.configure().dataSource(dataSource).load().migrate();

        // THEN the sites are kept and a sitemap can be stored for an existing site
        assertThat(jdbcClient
                        .sql("select count(*) from index_plan")
                        .query(Long.class)
                        .single())
                .isEqualTo(2);
        int inserted = jdbcClient.sql("""
                        insert into site_sitemap (index_plan_id, url, source, kind)
                        select id, 'https://a.com/sitemap.xml', 'robots', 'urlset' from index_plan where domain = 'a.com'
                        """).update();
        assertThat(inserted).isEqualTo(1);
        assertThat(indexNames()).contains("site_sitemap_pkey", "site_sitemap_index_plan_id_url_key");
    }

    private static List<String> indexNames() {
        return jdbcClient
                .sql("select indexname from pg_indexes where tablename = 'site_sitemap'")
                .query(String.class)
                .list();
    }
}
