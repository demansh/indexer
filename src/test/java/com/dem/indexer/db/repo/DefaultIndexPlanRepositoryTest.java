package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.db.repo.model.PendingSite;
import com.dem.indexer.db.tables.records.IndexPlanRecord;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DefaultIndexPlanRepositoryTest {

    private static final OffsetDateTime CLEARED_AT =
            OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private IndexPlanRepository repository;

    @BeforeEach
    void clearIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
    }

    @Test
    void insertDomainsReturnsOnlyNewRows() {
        // GIVEN a plan that already contains one of the domains
        repository.insertDomains(List.of("a.com"));

        // WHEN a batch with the existing and two new domains is inserted
        int insertedRows = repository.insertDomains(List.of("a.com", "b.com", "c.com"));

        // THEN only the new domains are inserted
        assertThat(insertedRows).isEqualTo(2);
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(3);
    }

    @Test
    void insertDomainsWithEmptyBatchInsertsNothing() {
        // GIVEN an empty plan
        // WHEN an empty batch is inserted
        int insertedRows = repository.insertDomains(List.of());

        // THEN nothing is inserted
        assertThat(insertedRows).isZero();
        assertThat(dsl.fetchCount(INDEX_PLAN)).isZero();
    }

    @Test
    void fetchPendingReturnsRowsWithoutStatusInIdOrderAfterGivenId() {
        // GIVEN four domains, one of them already cleared
        repository.insertDomains(List.of("a.com", "b.com", "c.com", "d.com"));
        List<PendingSite> all = repository.fetchPending(0, 10);
        repository.saveClearance(all.get(2).id(), ClearanceResult.failed(null, null, "dns"), CLEARED_AT);

        // WHEN pending rows are fetched after the first id
        List<PendingSite> pending = repository.fetchPending(all.get(0).id(), 10);

        // THEN only uncleared rows after that id are returned, in id order
        assertThat(pending).containsExactly(all.get(1), all.get(3));
    }

    @Test
    void fetchPendingIsLimitedByBatchSize() {
        // GIVEN three pending domains
        repository.insertDomains(List.of("a.com", "b.com", "c.com"));

        // WHEN pending rows are fetched with a limit of two
        List<PendingSite> pending = repository.fetchPending(0, 2);

        // THEN the first two rows by id are returned
        assertThat(pending).extracting(PendingSite::domain).containsExactly("a.com", "b.com");
    }

    @Test
    void fetchPendingRejectsNonPositiveLimit() {
        // GIVEN a limit of zero
        // WHEN pending rows are fetched
        // THEN the call is rejected
        assertThatThrownBy(() -> repository.fetchPending(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void saveClearanceUpdatesExactlyOneRowWithAllColumns() {
        // GIVEN two pending domains
        repository.insertDomains(List.of("a.com", "b.com"));
        List<PendingSite> pending = repository.fetchPending(0, 10);
        ClearanceResult result = ClearanceResult.success("https://www.a.com/", "https://www.a.com/robots.txt");

        // WHEN the result of the first one is saved
        repository.saveClearance(pending.get(0).id(), result, CLEARED_AT);

        // THEN the first row has all clearance columns set and the second row is untouched
        IndexPlanRecord cleared = fetchRecord(pending.get(0).id());
        assertThat(cleared.getCanonicalUrl()).isEqualTo("https://www.a.com/");
        assertThat(cleared.getRobotsTxtUrl()).isEqualTo("https://www.a.com/robots.txt");
        assertThat(cleared.getClearanceStatus()).isEqualTo("success");
        assertThat(cleared.getClearanceError()).isNull();
        assertThat(cleared.getLastClearanceAt()).isEqualTo(CLEARED_AT);

        IndexPlanRecord untouched = fetchRecord(pending.get(1).id());
        assertThat(untouched.getClearanceStatus()).isNull();
        assertThat(untouched.getLastClearanceAt()).isNull();
    }

    @Test
    void saveClearanceStoresFailureReason() {
        // GIVEN a pending domain
        repository.insertDomains(List.of("a.com"));
        long id = repository.fetchPending(0, 1).getFirst().id();

        // WHEN a failed result is saved
        repository.saveClearance(id, ClearanceResult.failed("https://a.com/", null, "robots_404"), CLEARED_AT);

        // THEN the status and reason are stored
        IndexPlanRecord cleared = fetchRecord(id);
        assertThat(cleared.getClearanceStatus()).isEqualTo("failed");
        assertThat(cleared.getClearanceError()).isEqualTo("robots_404");
        assertThat(cleared.getCanonicalUrl()).isEqualTo("https://a.com/");
        assertThat(cleared.getRobotsTxtUrl()).isNull();
    }

    @Test
    void saveClearanceForUnknownIdFails() {
        // GIVEN an empty plan
        // WHEN a result is saved for an id that does not exist
        // THEN the call fails instead of silently updating nothing
        assertThatThrownBy(() ->
                        repository.saveClearance(Long.MAX_VALUE, ClearanceResult.failed(null, null, "dns"), CLEARED_AT))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(String.valueOf(Long.MAX_VALUE));
    }

    private IndexPlanRecord fetchRecord(long id) {
        return dsl.fetchSingle(INDEX_PLAN, INDEX_PLAN.ID.eq(id));
    }
}
