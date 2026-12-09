package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.db.repo.model.ClearanceStatus;
import com.dem.indexer.discovery.config.ClearanceProperties;
import com.dem.indexer.discovery.model.ClearanceSummary;
import com.dem.indexer.discovery.model.LoadSummary;
import com.dem.indexer.discovery.service.interfaces.ClearanceJobService;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;

class DefaultClearanceJobServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    private static final Duration GRACE_PERIOD = Duration.ofMillis(200);

    private final InMemoryIndexPlanRepository repository = new InMemoryIndexPlanRepository();
    private final AtomicInteger loads = new AtomicInteger();

    @Test
    void savesResultOfEverySiteWithClockTime() {
        // GIVEN five pending sites, fetched in batches of two, and a checker that succeeds for site0 only
        repository.withSites(5);
        SiteCheckService checker = domain -> domain.equals("site0.test")
                ? ClearanceResult.success("https://site0.test/", "https://site0.test/robots.txt")
                : ClearanceResult.failed(null, null, "dns");

        // WHEN the job runs
        ClearanceSummary summary = service(checker, 2, 3, 10).run(() -> false);

        // THEN the input is loaded, every site has a result saved at the clock time and the totals match
        assertThat(loads).hasValue(1);
        assertThat(repository.rows()).allSatisfy(row -> {
            assertThat(row.result()).isNotNull();
            assertThat(row.clearedAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        });
        assertThat(repository.row("site0.test").result().status()).isEqualTo(ClearanceStatus.SUCCESS);
        assertThat(summary.succeeded()).isEqualTo(1);
        assertThat(summary.failed()).isEqualTo(4);
        assertThat(summary.leftPending()).isZero();
        assertThat(summary.completed()).isTrue();
    }

    @Test
    void secondRunChecksNothing() {
        // GIVEN a run that has finished every site
        repository.withSites(3);
        AtomicInteger checks = new AtomicInteger();
        SiteCheckService checker = domain -> {
            checks.incrementAndGet();
            return ClearanceResult.failed(null, null, "dns");
        };
        ClearanceJobService service = service(checker, 10, 2, 10);
        service.run(() -> false);

        // WHEN the job runs again
        ClearanceSummary second = service.run(() -> false);

        // THEN the input is loaded again but no site is checked twice
        assertThat(loads).hasValue(2);
        assertThat(checks).hasValue(3);
        assertThat(second.processed()).isZero();
        assertThat(second.completed()).isTrue();
    }

    @Test
    void neverRunsMoreThanConcurrencySitesAtOnce() {
        // GIVEN forty sites, a concurrency of four and a checker that tracks how many checks overlap
        repository.withSites(40);
        AtomicInteger inFlight = new AtomicInteger();
        AtomicInteger maxInFlight = new AtomicInteger();
        SiteCheckService checker = domain -> {
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            try {
                Thread.sleep(20);
                return ClearanceResult.failed(null, null, "dns");
            } finally {
                inFlight.decrementAndGet();
            }
        };

        // WHEN the job runs
        ClearanceSummary summary = service(checker, 7, 4, 10).run(() -> false);

        // THEN all sites are processed and at most four were in flight at any time, reaching the limit
        assertThat(summary.processed()).isEqualTo(40);
        assertThat(maxInFlight).hasValue(4);
    }

    @Test
    void checkerExceptionIsSavedAsInternalFailure() {
        // GIVEN three sites and a checker that throws for site1
        repository.withSites(3);
        SiteCheckService checker = domain -> {
            if (domain.equals("site1.test")) {
                throw new IllegalStateException("boom");
            }
            return ClearanceResult.failed(null, null, "dns");
        };

        // WHEN the job runs
        ClearanceSummary summary = service(checker, 10, 2, 10).run(() -> false);

        // THEN site1 is failed with reason internal and the other sites are processed too
        assertThat(repository.row("site1.test").result()).isEqualTo(ClearanceResult.failed(null, null, "internal"));
        assertThat(repository.pendingCount()).isZero();
        assertThat(summary.failed()).isEqualTo(3);
        assertThat(summary.completed()).isTrue();
    }

    @Test
    void sitesInFlightAfterGracePeriodStayPending() {
        // GIVEN two quick sites and two sites whose checks block until interrupted
        repository.withSites(4);
        CountDownLatch slowStarted = new CountDownLatch(2);
        SiteCheckService checker = domain -> {
            if (domain.equals("site2.test") || domain.equals("site3.test")) {
                slowStarted.countDown();
                Thread.sleep(Duration.ofMinutes(1));
            }
            return ClearanceResult.failed(null, null, "dns");
        };

        // WHEN shutdown is requested once both slow checks are in flight
        ClearanceSummary summary = service(checker, 10, 4, 10).run(() -> slowStarted.getCount() == 0);

        // THEN the quick sites are saved, the slow ones stay pending and the run is not complete
        assertThat(repository.row("site0.test").result()).isNotNull();
        assertThat(repository.row("site1.test").result()).isNotNull();
        assertThat(repository.row("site2.test").result()).isNull();
        assertThat(repository.row("site3.test").result()).isNull();
        assertThat(summary.leftPending()).isEqualTo(2);
        assertThat(summary.completed()).isFalse();
    }

    @Test
    void siteFinishingWithinGracePeriodIsSaved() {
        // GIVEN one site whose check finishes shortly after shutdown is requested
        repository.withSites(1);
        AtomicBoolean checkStarted = new AtomicBoolean();
        SiteCheckService checker = domain -> {
            checkStarted.set(true);
            Thread.sleep(GRACE_PERIOD.dividedBy(4));
            return ClearanceResult.failed(null, null, "dns");
        };

        // WHEN shutdown is requested while the check is in flight
        ClearanceSummary summary = service(checker, 10, 1, 10).run(checkStarted::get);

        // THEN the result is saved
        assertThat(repository.row("site0.test").result()).isNotNull();
        assertThat(summary.failed()).isEqualTo(1);
    }

    @Test
    void stopsAfterMaxConsecutiveSaveErrors() {
        // GIVEN twenty sites, a database that rejects every save and a limit of three consecutive save errors
        repository.withSites(20);
        repository.failSavesWhere(id -> true);
        SiteCheckService checker = domain -> ClearanceResult.failed(null, null, "dns");

        // WHEN the job runs one site at a time
        ClearanceSummary summary = service(checker, 10, 1, 3).run(() -> false);

        // THEN it stops after three failed saves and every site stays pending
        assertThat(repository.saveAttempts()).isEqualTo(3);
        assertThat(repository.pendingCount()).isEqualTo(20);
        assertThat(summary.leftPending()).isEqualTo(3);
        assertThat(summary.completed()).isFalse();
    }

    @Test
    void siteWithFailedSaveIsNotRetriedInSameRun() {
        // GIVEN three sites and a database that rejects the save of site1 only
        repository.withSites(3);
        long failingId = repository.idOf("site1.test");
        repository.failSavesWhere(id -> id == failingId);
        AtomicInteger checks = new AtomicInteger();
        SiteCheckService checker = domain -> {
            checks.incrementAndGet();
            return ClearanceResult.failed(null, null, "dns");
        };

        // WHEN the job runs
        ClearanceSummary summary = service(checker, 1, 1, 10).run(() -> false);

        // THEN site1 stays pending, each site is checked once and the run completes
        assertThat(repository.row("site1.test").result()).isNull();
        assertThat(checks).hasValue(3);
        assertThat(summary.leftPending()).isEqualTo(1);
        assertThat(summary.completed()).isTrue();
    }

    @Test
    void failedFetchStopsRunAtOnce() {
        // GIVEN pending sites and a database that rejects every fetch
        repository.withSites(3);
        repository.failFetches();
        AtomicInteger checks = new AtomicInteger();
        SiteCheckService checker = domain -> {
            checks.incrementAndGet();
            return ClearanceResult.failed(null, null, "dns");
        };

        // WHEN the job runs
        ClearanceSummary summary = service(checker, 10, 2, 10).run(() -> false);

        // THEN no site is checked and the run is not complete
        assertThat(checks).hasValue(0);
        assertThat(summary.completed()).isFalse();
    }

    private ClearanceJobService service(
            SiteCheckService checker, int fetchBatchSize, int concurrency, int maxConsecutiveDbErrors) {
        ClearanceProperties properties = new ClearanceProperties(
                null,
                1,
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                Duration.ofSeconds(1),
                "indexer-test",
                true,
                fetchBatchSize,
                concurrency,
                5,
                GRACE_PERIOD,
                maxConsecutiveDbErrors);
        return new DefaultClearanceJobService(
                () -> {
                    loads.incrementAndGet();
                    return new LoadSummary(0, 0);
                },
                repository,
                checker,
                properties,
                Clock.fixed(NOW, ZoneOffset.UTC));
    }
}
