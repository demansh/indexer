package com.dem.indexer.db;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import org.jooq.DSLContext;
import org.jooq.SQLDialect;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JooqDslContextTest {

    @Autowired
    private DSLContext dsl;

    @Test
    void dslContextUsesPostgresDialect() {
        // GIVEN an application started against Postgres
        // WHEN the dialect of the auto-configured DSLContext is read
        SQLDialect dialect = dsl.dialect();

        // THEN it is detected as Postgres
        assertThat(dialect.family()).isEqualTo(SQLDialect.POSTGRES);
    }

    @Test
    void dslContextExecutesQueriesAgainstDatabase() {
        // GIVEN an application started against Postgres
        // WHEN a constant is selected via the DSLContext
        Integer selected = dsl.selectOne().fetchOne(0, Integer.class);

        // THEN the database returns it
        assertThat(selected).isEqualTo(1);
    }
}
