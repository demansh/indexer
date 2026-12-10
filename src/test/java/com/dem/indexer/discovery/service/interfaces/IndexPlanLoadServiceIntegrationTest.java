package com.dem.indexer.discovery.service.interfaces;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.discovery.model.LoadSummary;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        properties = {
            "indexer.role=discovery",
            "indexer.discovery.load-batch-size=2",
            "indexer.discovery.user-agent=indexer-test"
        })
@Import(TestcontainersConfiguration.class)
class IndexPlanLoadServiceIntegrationTest {

    private static final Path INPUT_FILE = createInputFile();

    @Autowired
    private DSLContext dsl;

    @Autowired
    private IndexPlanLoadService service;

    @DynamicPropertySource
    static void inputFile(DynamicPropertyRegistry registry) {
        registry.add("indexer.discovery.input-file", () -> INPUT_FILE.toUri().toString());
    }

    @BeforeEach
    void clearIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
    }

    @Test
    void secondLoadOfSameFileInsertsNothing() {
        // GIVEN a file with five domains, larger than one batch
        // WHEN the file is loaded twice
        LoadSummary first = service.load();
        LoadSummary second = service.load();

        // THEN the first load inserts every domain and the second one inserts nothing
        assertThat(first).isEqualTo(new LoadSummary(5, 5));
        assertThat(second).isEqualTo(new LoadSummary(5, 0));
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(5);
    }

    private static Path createInputFile() {
        try {
            Path file = Files.createTempFile("index-plan-", ".txt");
            file.toFile().deleteOnExit();
            return Files.write(file, List.of("a.com", "b.com", "c.com", "d.com", "e.com"));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create the index plan input file", e);
        }
    }
}
