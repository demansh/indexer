package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.LoadSummary;
import com.dem.indexer.discovery.service.interfaces.IndexPlanLoadService;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.core.io.FileSystemResource;

class DefaultIndexPlanLoadServiceTest {

    private static final int SMALL_BATCH_SIZE = 2;

    private final InMemoryIndexPlanRepository repository = new InMemoryIndexPlanRepository();

    @TempDir
    private Path tempDir;

    @Test
    void insertsInBatchesOfConfiguredSize() throws IOException {
        // GIVEN a file with five domains and a batch size of two
        Path inputFile = writeLines("a.com", "b.com", "c.com", "d.com", "e.com");

        // WHEN the file is loaded
        LoadSummary summary = serviceFor(inputFile).load();

        // THEN the domains are inserted in batches of two, then the rest
        assertThat(summary).isEqualTo(new LoadSummary(5, 5));
        assertThat(repository.batches)
                .containsExactly(List.of("a.com", "b.com"), List.of("c.com", "d.com"), List.of("e.com"));
    }

    @Test
    void linesAreNormalizedAndEmptyLinesSkipped() throws IOException {
        // GIVEN a file with mixed case, surrounding spaces, blank lines and a duplicate after normalization
        Path inputFile = writeLines("  Example.COM ", "", "   ", "\tfoo.org\t", "EXAMPLE.com");

        // WHEN the file is loaded
        LoadSummary summary = serviceFor(inputFile).load();

        // THEN domains are stored trimmed and lowercase, once each
        assertThat(summary).isEqualTo(new LoadSummary(5, 2));
        assertThat(repository.domains).containsExactly("example.com", "foo.org");
    }

    @Test
    void emptyFileInsertsNothing() throws IOException {
        // GIVEN an empty file
        Path inputFile = writeLines();

        // WHEN it is loaded
        LoadSummary summary = serviceFor(inputFile).load();

        // THEN nothing is read or inserted
        assertThat(summary).isEqualTo(new LoadSummary(0, 0));
        assertThat(repository.domains).isEmpty();
    }

    @Test
    void missingFileFails() {
        // GIVEN a path to a file that does not exist
        Path inputFile = tempDir.resolve("missing.txt");

        // WHEN it is loaded
        // THEN the load fails with the file path in the message
        assertThatThrownBy(() -> serviceFor(inputFile).load())
                .isInstanceOf(UncheckedIOException.class)
                .hasMessageContaining(inputFile.toString());
    }

    @Test
    void missingInputFilePropertyFails() {
        // GIVEN a service without an input file
        IndexPlanLoadService service = serviceFor(null);

        // WHEN it loads
        // THEN the load fails naming the property
        assertThatThrownBy(service::load)
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("indexer.discovery.input-file");
    }

    private IndexPlanLoadService serviceFor(Path inputFile) {
        return new DefaultIndexPlanLoadService(
                repository,
                new DiscoveryProperties(
                        inputFile == null ? null : new FileSystemResource(inputFile),
                        SMALL_BATCH_SIZE,
                        Duration.ofSeconds(5),
                        Duration.ofSeconds(10),
                        Duration.ofSeconds(10),
                        null,
                        false,
                        1000,
                        200,
                        1000,
                        Duration.ofSeconds(20),
                        10,
                        Duration.ofDays(30),
                        Duration.ofDays(1),
                        Duration.ofDays(7),
                        Duration.ofDays(90),
                        6,
                        0.1,
                        Duration.ofMinutes(5),
                        50));
    }

    private Path writeLines(String... lines) throws IOException {
        return Files.write(tempDir.resolve("sites.txt"), List.of(lines));
    }

    private static final class InMemoryIndexPlanRepository implements IndexPlanRepository {

        private final Set<String> domains = new LinkedHashSet<>();
        private final List<List<String>> batches = new ArrayList<>();

        @Override
        public int insertDomains(Collection<String> batch) {
            batches.add(List.copyOf(batch));
            return (int) batch.stream().filter(domains::add).count();
        }

        @Override
        public List<DueSite> fetchDue(OffsetDateTime dueBy, DueCursor after, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public void saveDiscovery(
                long id, DiscoveryResult result, OffsetDateTime discoveredAt, DiscoverySchedule schedule) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean requestEarlyRecheck(long id, OffsetDateTime now) {
            throw new UnsupportedOperationException();
        }

        @Override
        public List<IndexPlanEntry> fetchPage(long offset, int limit) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<IndexPlanEntry> fetchById(long id) {
            throw new UnsupportedOperationException();
        }

        @Override
        public long countAll() {
            throw new UnsupportedOperationException();
        }
    }
}
