package com.dem.indexer.db;

import static com.dem.indexer.db.Tables.PLACEHOLDER;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.tables.records.PlaceholderRecord;
import org.jooq.DSLContext;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class JooqPlaceholderTest {

    @Autowired
    private DSLContext dsl;

    @Test
    void insertedPlaceholderIsReadBackById() {
        // GIVEN a placeholder row inserted via the generated table
        Long insertedId = dsl.insertInto(PLACEHOLDER)
                .set(PLACEHOLDER.NAME, "jooq-roundtrip")
                .returning(PLACEHOLDER.ID)
                .fetchOne(PLACEHOLDER.ID);

        // WHEN the row is selected by its id
        PlaceholderRecord loaded =
                dsl.selectFrom(PLACEHOLDER).where(PLACEHOLDER.ID.eq(insertedId)).fetchOne();

        // THEN the stored values are returned and defaults are applied by the database
        assertThat(loaded).isNotNull();
        assertThat(loaded.getName()).isEqualTo("jooq-roundtrip");
        assertThat(loaded.getCreatedAt()).isNotNull();
    }
}
