package com.dem.indexer.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DatabaseConnectivityTest {

    @Autowired
    private JdbcClient jdbcClient;

    @Test
    void executesQueryAgainstDatabase() {
        // GIVEN a context connected to a Testcontainers Postgres
        // WHEN a trivial query is executed
        Integer result = jdbcClient.sql("select 1").query(Integer.class).single();

        // THEN the database returns the value
        assertThat(result).isEqualTo(1);
    }
}
