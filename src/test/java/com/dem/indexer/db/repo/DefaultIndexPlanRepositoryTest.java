package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.db.tables.records.IndexPlanRecord;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final DiscoveryResult SUCCESS =
            DiscoveryResult.success("https://www.a.com/", "https://www.a.com/robots.txt");
    private static final DiscoveryResult FAILURE = DiscoveryResult.failed(null, null, "dns");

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
    void fetchDueReturnsNeverAttemptedThenOverdueRowsAndSkipsLaterAndRetiredOnes() {
        // GIVEN never-attempted, overdue, later and retired rows
        repository.insertDomains(List.of("new1.com", "overdue-hour.com", "new2.com", "overdue-day.com"));
        repository.insertDomains(List.of("later.com", "retired.com", "due-now.com"));
        save("overdue-hour.com", FAILURE, new DiscoverySchedule(NOW.minusHours(1), 1));
        save("overdue-day.com", FAILURE, new DiscoverySchedule(NOW.minusDays(1), 1));
        save("later.com", SUCCESS, new DiscoverySchedule(NOW.plusSeconds(1), 0));
        save("retired.com", FAILURE, DiscoverySchedule.retired(6));
        save("due-now.com", SUCCESS, new DiscoverySchedule(NOW, 0));

        // WHEN rows due by now are fetched from the start
        List<DueSite> due = repository.fetchDue(NOW, DueCursor.START, 10);

        // THEN never-attempted rows come first in id order, then overdue rows from the oldest
        assertThat(due)
                .extracting(DueSite::domain)
                .containsExactly("new1.com", "new2.com", "overdue-day.com", "overdue-hour.com", "due-now.com");
        assertThat(due.getFirst().dueAt()).isEqualTo(DueCursor.NEVER_ATTEMPTED_DUE_AT);
        assertThat(due.get(2).dueAt()).isEqualTo(NOW.minusDays(1));
        assertThat(due.get(2).failures()).isEqualTo(1);
    }

    @Test
    void fetchDueContinuesAfterCursorWithinLimit() {
        // GIVEN two never-attempted and two overdue rows
        repository.insertDomains(List.of("a.com", "b.com", "c.com", "d.com"));
        save("c.com", FAILURE, new DiscoverySchedule(NOW.minusDays(2), 1));
        save("d.com", FAILURE, new DiscoverySchedule(NOW.minusDays(1), 1));

        // WHEN rows are fetched page by page with a limit of two
        List<DueSite> first = repository.fetchDue(NOW, DueCursor.START, 2);
        List<DueSite> second = repository.fetchDue(NOW, DueCursor.after(first.getLast()), 2);
        List<DueSite> third = repository.fetchDue(NOW, DueCursor.after(second.getLast()), 2);

        // THEN the pages cover every due row once, in order, across the never-attempted boundary
        assertThat(first).extracting(DueSite::domain).containsExactly("a.com", "b.com");
        assertThat(second).extracting(DueSite::domain).containsExactly("c.com", "d.com");
        assertThat(third).isEmpty();
    }

    @Test
    void rowSavedWithFutureTimeIsNotFetchedAgainWithinSamePass() {
        // GIVEN a pass that started at NOW and has fetched one row
        repository.insertDomains(List.of("a.com", "b.com"));
        List<DueSite> first = repository.fetchDue(NOW, DueCursor.START, 1);

        // WHEN the row is saved with a next time after the pass start and the pass fetches again from the start
        save("a.com", SUCCESS, new DiscoverySchedule(NOW.plusDays(30), 0));
        List<DueSite> again = repository.fetchDue(NOW, DueCursor.START, 10);

        // THEN only the other row is due
        assertThat(first).extracting(DueSite::domain).containsExactly("a.com");
        assertThat(again).extracting(DueSite::domain).containsExactly("b.com");
    }

    @Test
    void fetchDueRejectsNonPositiveLimit() {
        // GIVEN a limit of zero
        // WHEN due rows are fetched
        // THEN the call is rejected
        assertThatThrownBy(() -> repository.fetchDue(NOW, DueCursor.START, 0))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void saveDiscoveryUpdatesExactlyOneRowWithAllColumns() {
        // GIVEN two never-attempted domains
        repository.insertDomains(List.of("a.com", "b.com"));

        // WHEN the result of the first one is saved
        save("a.com", SUCCESS, new DiscoverySchedule(NOW.plusDays(30), 0));

        // THEN the first row has all discovery columns set and the second row is untouched
        IndexPlanRecord saved = fetchRecord("a.com");
        assertThat(saved.getCanonicalUrl()).isEqualTo("https://www.a.com/");
        assertThat(saved.getRobotsTxtUrl()).isEqualTo("https://www.a.com/robots.txt");
        assertThat(saved.getDiscoveryStatus()).isEqualTo("success");
        assertThat(saved.getDiscoveryError()).isNull();
        assertThat(saved.getLastDiscoveryAt()).isEqualTo(NOW);
        assertThat(saved.getNextDiscoveryAt()).isEqualTo(NOW.plusDays(30));
        assertThat(saved.getDiscoveryFailures()).isZero();

        IndexPlanRecord untouched = fetchRecord("b.com");
        assertThat(untouched.getDiscoveryStatus()).isNull();
        assertThat(untouched.getLastDiscoveryAt()).isNull();
        assertThat(untouched.getNextDiscoveryAt()).isNull();
    }

    @Test
    void saveDiscoveryStoresFailureReasonAndCounter() {
        // GIVEN a never-attempted domain
        repository.insertDomains(List.of("a.com"));

        // WHEN a failed result is saved
        save("a.com", DiscoveryResult.failed("https://a.com/", null, "robots_404"), new DiscoverySchedule(NOW, 2));

        // THEN the status, reason and counter are stored
        IndexPlanRecord saved = fetchRecord("a.com");
        assertThat(saved.getDiscoveryStatus()).isEqualTo("failed");
        assertThat(saved.getDiscoveryError()).isEqualTo("robots_404");
        assertThat(saved.getCanonicalUrl()).isEqualTo("https://a.com/");
        assertThat(saved.getRobotsTxtUrl()).isNull();
        assertThat(saved.getDiscoveryFailures()).isEqualTo(2);
    }

    @Test
    void failedRecheckKeepsUrlsOfSuccessfulSite() {
        // GIVEN a site that has passed discovery
        repository.insertDomains(List.of("a.com"));
        save("a.com", SUCCESS, new DiscoverySchedule(NOW, 0));

        // WHEN a re-check fails with other URLs
        save(
                "a.com",
                DiscoveryResult.failed("https://moved.a.com/", null, "robots_http_503"),
                new DiscoverySchedule(NOW.plusDays(1), 1));

        // THEN the site is failed but keeps its URLs
        IndexPlanRecord saved = fetchRecord("a.com");
        assertThat(saved.getDiscoveryStatus()).isEqualTo("failed");
        assertThat(saved.getDiscoveryError()).isEqualTo("robots_http_503");
        assertThat(saved.getCanonicalUrl()).isEqualTo("https://www.a.com/");
        assertThat(saved.getRobotsTxtUrl()).isEqualTo("https://www.a.com/robots.txt");
    }

    @Test
    void successfulRecheckReplacesUrls() {
        // GIVEN a site that has passed discovery
        repository.insertDomains(List.of("a.com"));
        save("a.com", SUCCESS, new DiscoverySchedule(NOW, 0));

        // WHEN a re-check succeeds with other URLs
        save(
                "a.com",
                DiscoveryResult.success("https://a.com/", "https://a.com/robots.txt"),
                new DiscoverySchedule(NOW.plusDays(30), 0));

        // THEN the new URLs are stored
        assertThat(fetchRecord("a.com").getCanonicalUrl()).isEqualTo("https://a.com/");
        assertThat(fetchRecord("a.com").getRobotsTxtUrl()).isEqualTo("https://a.com/robots.txt");
    }

    @Test
    void saveDiscoveryForUnknownIdFails() {
        // GIVEN an empty plan
        // WHEN a result is saved for an id that does not exist
        // THEN the call fails instead of silently updating nothing
        assertThatThrownBy(() -> repository.saveDiscovery(Long.MAX_VALUE, FAILURE, NOW, new DiscoverySchedule(NOW, 1)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining(String.valueOf(Long.MAX_VALUE));
    }

    @Test
    void earlyRecheckMakesScheduledRowDueAtOnce() {
        // GIVEN a site due in a month
        repository.insertDomains(List.of("a.com"));
        save("a.com", SUCCESS, new DiscoverySchedule(NOW.plusDays(30), 0));

        // WHEN an early re-check is requested
        boolean requested = repository.requestEarlyRecheck(idOf("a.com"), NOW.plusMinutes(1));

        // THEN the row is due at the request time
        assertThat(requested).isTrue();
        assertThat(fetchRecord("a.com").getNextDiscoveryAt()).isEqualTo(NOW.plusMinutes(1));
        assertThat(repository.fetchDue(NOW.plusMinutes(1), DueCursor.START, 10))
                .extracting(DueSite::domain)
                .containsExactly("a.com");
    }

    @Test
    void earlyRecheckDoesNotPostponeOverdueRow() {
        // GIVEN a site overdue by a day
        repository.insertDomains(List.of("a.com"));
        save("a.com", FAILURE, new DiscoverySchedule(NOW.minusDays(1), 1));

        // WHEN an early re-check is requested
        repository.requestEarlyRecheck(idOf("a.com"), NOW);

        // THEN its due time stays as it was
        assertThat(fetchRecord("a.com").getNextDiscoveryAt()).isEqualTo(NOW.minusDays(1));
    }

    @Test
    void earlyRecheckDoesNotReviveRetiredOrTouchNeverAttemptedRow() {
        // GIVEN a retired site and a site never checked
        repository.insertDomains(List.of("retired.com", "new.com"));
        save("retired.com", FAILURE, DiscoverySchedule.retired(6));

        // WHEN early re-checks are requested for both
        boolean retiredRequested = repository.requestEarlyRecheck(idOf("retired.com"), NOW);
        boolean newRequested = repository.requestEarlyRecheck(idOf("new.com"), NOW);

        // THEN nothing changes: the retired row stays without a next time, the new one stays due
        assertThat(retiredRequested).isFalse();
        assertThat(newRequested).isFalse();
        assertThat(fetchRecord("retired.com").getNextDiscoveryAt()).isNull();
        assertThat(fetchRecord("new.com").getNextDiscoveryAt()).isNull();
        assertThat(repository.fetchDue(NOW, DueCursor.START, 10))
                .extracting(DueSite::domain)
                .containsExactly("new.com");
    }

    @Test
    void fetchPageReturnsAllColumnsInIdOrderWithOffset() {
        // GIVEN three domains, the second one cleared
        repository.insertDomains(List.of("a.com", "b.com", "c.com"));
        save("b.com", DiscoveryResult.failed("https://b.com/", null, "robots_404"), new DiscoverySchedule(NOW, 3));

        // WHEN a page of two rows is fetched after skipping the first row
        List<IndexPlanEntry> page = repository.fetchPage(1, 2);

        // THEN the second and third rows are returned with every column
        assertThat(page).extracting(IndexPlanEntry::domain).containsExactly("b.com", "c.com");
        IndexPlanEntry cleared = page.getFirst();
        assertThat(cleared.id()).isEqualTo(idOf("b.com"));
        assertThat(cleared.canonicalUrl()).isEqualTo("https://b.com/");
        assertThat(cleared.robotsTxtUrl()).isNull();
        assertThat(cleared.discoveryStatus()).isEqualTo("failed");
        assertThat(cleared.discoveryError()).isEqualTo("robots_404");
        assertThat(cleared.lastDiscoveryAt()).isEqualTo(NOW);
        assertThat(cleared.nextDiscoveryAt()).isEqualTo(NOW);
        assertThat(cleared.discoveryFailures()).isEqualTo(3);
        assertThat(cleared.createdAt()).isNotNull();
        assertThat(page.get(1).discoveryStatus()).isNull();
    }

    @Test
    void fetchPageRejectsInvalidArguments() {
        // GIVEN a negative offset or a non-positive limit
        // WHEN a page is fetched
        // THEN the call is rejected
        assertThatThrownBy(() -> repository.fetchPage(-1, 10)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> repository.fetchPage(0, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void countAllCountsEveryRow() {
        // GIVEN two domains, one of them cleared
        repository.insertDomains(List.of("a.com", "b.com"));
        save("a.com", FAILURE, new DiscoverySchedule(NOW, 1));

        // WHEN the rows are counted
        // THEN pending and cleared rows are both counted
        assertThat(repository.countAll()).isEqualTo(2);
    }

    private void save(String domain, DiscoveryResult result, DiscoverySchedule schedule) {
        repository.saveDiscovery(idOf(domain), result, NOW, schedule);
    }

    private long idOf(String domain) {
        return fetchRecord(domain).getId();
    }

    private IndexPlanRecord fetchRecord(String domain) {
        return dsl.fetchSingle(INDEX_PLAN, INDEX_PLAN.DOMAIN.eq(domain));
    }
}
