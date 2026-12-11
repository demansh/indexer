package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoveryStatus;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import com.dem.indexer.discovery.model.LoadSummary;
import com.dem.indexer.discovery.model.SiteObservation;
import com.dem.indexer.discovery.service.interfaces.DiscoveryJobService;
import com.dem.indexer.discovery.service.interfaces.SiteDiscoveryService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;

class DefaultDiscoveryJobServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-09T10:00:00Z");
    private static final Duration GRACE_PERIOD = Duration.ofMillis(200);
    private static final Duration IDLE_POLL_INTERVAL = Duration.ofMillis(100);

    private final InMemoryIndexPlanRepository repository = new InMemoryIndexPlanRepository();
    private final AtomicInteger loads = new AtomicInteger();

    @Test
    void savesResultOfEverySiteWithClockTime() {
        // GIVEN five pending sites, fetched in batches of two, and a checker that succeeds for site0 only
        repository.withSites(5);
        Checker checker = domain -> domain.equals("site0.test")
                ? DiscoveryResult.success("https://site0.test/", "https://site0.test/robots.txt")
                : DiscoveryResult.failed(null, null, "dns");

        // WHEN the job runs
        DiscoveryPassSummary summary = service(checker, 2, 3, 10).runPass(() -> false);

        // THEN every site has a result saved at the clock time and the totals match
        assertThat(repository.rows()).allSatisfy(row -> {
            assertThat(row.result()).isNotNull();
            assertThat(row.discoveredAt()).isEqualTo(OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC));
        });
        assertThat(repository.row("site0.test").result().status()).isEqualTo(DiscoveryStatus.SUCCESS);
        assertThat(summary.succeeded()).isEqualTo(1);
        assertThat(summary.failed()).isEqualTo(4);
        assertThat(summary.leftPending()).isZero();
        assertThat(summary.completed()).isTrue();
    }

    @Test
    void secondPassAtSameTimeChecksNothing() {
        // GIVEN a pass that has finished every site
        repository.withSites(3);
        AtomicInteger checks = new AtomicInteger();
        Checker checker = domain -> {
            checks.incrementAndGet();
            return DiscoveryResult.failed(null, null, "dns");
        };
        DiscoveryJobService service = service(checker, 10, 2, 10);
        service.runPass(() -> false);

        // WHEN another pass runs at the same time
        DiscoveryPassSummary second = service.runPass(() -> false);

        // THEN no site is checked twice: every saved site is due later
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
        Checker checker = domain -> {
            maxInFlight.accumulateAndGet(inFlight.incrementAndGet(), Math::max);
            try {
                Thread.sleep(20);
                return DiscoveryResult.failed(null, null, "dns");
            } finally {
                inFlight.decrementAndGet();
            }
        };

        // WHEN the job runs
        DiscoveryPassSummary summary = service(checker, 7, 4, 10).runPass(() -> false);

        // THEN all sites are processed and at most four were in flight at any time, reaching the limit
        assertThat(summary.processed()).isEqualTo(40);
        assertThat(maxInFlight).hasValue(4);
    }

    @Test
    void checkerExceptionIsSavedAsInternalFailure() {
        // GIVEN three sites and a checker that throws for site1
        repository.withSites(3);
        Checker checker = domain -> {
            if (domain.equals("site1.test")) {
                throw new IllegalStateException("boom");
            }
            return DiscoveryResult.failed(null, null, "dns");
        };

        // WHEN the job runs
        DiscoveryPassSummary summary = service(checker, 10, 2, 10).runPass(() -> false);

        // THEN site1 is failed with reason internal and the other sites are processed too
        assertThat(repository.row("site1.test").result()).isEqualTo(DiscoveryResult.failed(null, null, "internal"));
        assertThat(repository.pendingCount()).isZero();
        assertThat(summary.failed()).isEqualTo(3);
        assertThat(summary.completed()).isTrue();
    }

    @Test
    void sitesInFlightAfterGracePeriodStayPending() {
        // GIVEN two quick sites and two sites whose checks block until interrupted
        repository.withSites(4);
        CountDownLatch slowStarted = new CountDownLatch(2);
        Checker checker = domain -> {
            if (domain.equals("site2.test") || domain.equals("site3.test")) {
                slowStarted.countDown();
                Thread.sleep(Duration.ofMinutes(1));
            }
            return DiscoveryResult.failed(null, null, "dns");
        };

        // WHEN shutdown is requested once both slow checks are in flight
        DiscoveryPassSummary summary = service(checker, 10, 4, 10).runPass(() -> slowStarted.getCount() == 0);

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
        Checker checker = domain -> {
            checkStarted.set(true);
            Thread.sleep(GRACE_PERIOD.dividedBy(4));
            return DiscoveryResult.failed(null, null, "dns");
        };

        // WHEN shutdown is requested while the check is in flight
        DiscoveryPassSummary summary = service(checker, 10, 1, 10).runPass(checkStarted::get);

        // THEN the result is saved
        assertThat(repository.row("site0.test").result()).isNotNull();
        assertThat(summary.failed()).isEqualTo(1);
    }

    @Test
    void stopsAfterMaxConsecutiveSaveErrors() {
        // GIVEN twenty sites, a database that rejects every save and a limit of three consecutive save errors
        repository.withSites(20);
        repository.failSavesWhere(id -> true);
        Checker checker = domain -> DiscoveryResult.failed(null, null, "dns");

        // WHEN the job runs one site at a time
        DiscoveryPassSummary summary = service(checker, 10, 1, 3).runPass(() -> false);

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
        Checker checker = domain -> {
            checks.incrementAndGet();
            return DiscoveryResult.failed(null, null, "dns");
        };

        // WHEN the job runs
        DiscoveryPassSummary summary = service(checker, 1, 1, 10).runPass(() -> false);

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
        Checker checker = domain -> {
            checks.incrementAndGet();
            return DiscoveryResult.failed(null, null, "dns");
        };

        // WHEN the job runs
        DiscoveryPassSummary summary = service(checker, 10, 2, 10).runPass(() -> false);

        // THEN no site is checked and the run is not complete
        assertThat(checks).hasValue(0);
        assertThat(summary.completed()).isFalse();
    }

    @Test
    void savesNextTimeAndFailuresFromSchedulePolicy() {
        // GIVEN a successful site, a site failing with a transient error and one failing with a permanent error
        repository.withSites(3);
        Checker checker = domain -> switch (domain) {
            case "site0.test" -> DiscoveryResult.success("https://site0.test/", "https://site0.test/robots.txt");
            case "site1.test" -> DiscoveryResult.failed(null, null, "timeout");
            default -> DiscoveryResult.failed(null, null, "dns");
        };

        // WHEN a pass runs
        service(checker, 10, 3, 10).runPass(() -> false);

        // THEN success is re-checked after 30 days, the transient failure after 1 day and the permanent one after 7
        assertThat(repository.row("site0.test").nextDiscoveryAt()).isEqualTo(at(NOW.plus(Duration.ofDays(30))));
        assertThat(repository.row("site0.test").failures()).isZero();
        assertThat(repository.row("site1.test").nextDiscoveryAt()).isEqualTo(at(NOW.plus(Duration.ofDays(1))));
        assertThat(repository.row("site1.test").failures()).isEqualTo(1);
        assertThat(repository.row("site2.test").nextDiscoveryAt()).isEqualTo(at(NOW.plus(Duration.ofDays(7))));
        assertThat(repository.row("site2.test").failures()).isEqualTo(1);
    }

    @Test
    void processesNeverAttemptedSitesFirstThenOverdueOnesAndSkipsLaterAndRetiredOnes() {
        // GIVEN overdue, never-attempted, later and retired sites
        repository.withSites(5);
        DiscoveryResult failure = DiscoveryResult.failed(null, null, "dns");
        repository.schedule("site0.test", failure, at(NOW.minus(Duration.ofHours(1))), 1);
        repository.schedule("site1.test", failure, at(NOW.minus(Duration.ofDays(2))), 1);
        repository.schedule("site3.test", failure, at(NOW.plus(Duration.ofHours(1))), 1);
        repository.schedule("site4.test", failure, null, 6);
        List<String> checked = new CopyOnWriteArrayList<>();
        Checker checker = domain -> {
            checked.add(domain);
            return failure;
        };

        // WHEN a pass runs one site at a time
        DiscoveryPassSummary summary = service(checker, 1, 1, 10).runPass(() -> false);

        // THEN the never-attempted site goes first, then the overdue ones from the oldest, and nothing else
        assertThat(checked).containsExactly("site2.test", "site1.test", "site0.test");
        assertThat(summary.processed()).isEqualTo(3);
    }

    @Test
    void countsRetiredSites() {
        // GIVEN a site with five failures in a row and a limit of six
        repository.withSites(1);
        repository.schedule("site0.test", DiscoveryResult.failed(null, null, "dns"), at(NOW), 5);

        // WHEN it fails again
        DiscoveryPassSummary summary = service(domain -> DiscoveryResult.failed(null, null, "tls"), 10, 1, 10)
                .runPass(() -> false);

        // THEN it is retired with no next time
        assertThat(summary.failed()).isEqualTo(1);
        assertThat(summary.retired()).isEqualTo(1);
        assertThat(repository.row("site0.test").nextDiscoveryAt()).isNull();
        assertThat(repository.row("site0.test").failures()).isEqualTo(6);
    }

    @Test
    void jobLoadsInputOnceAndPicksUpSitesThatBecomeDue() throws InterruptedException {
        // GIVEN one site, a clock that can move and a job with a short idle poll interval
        repository.withSites(1);
        MutableClock clock = new MutableClock(NOW);
        AtomicInteger checks = new AtomicInteger();
        Checker checker = domain -> {
            checks.incrementAndGet();
            return DiscoveryResult.failed(null, null, "timeout");
        };
        DiscoveryJobService service = service(checker, 10, 1, 10, clock);
        AtomicBoolean stop = new AtomicBoolean();
        Thread job = Thread.ofVirtual().start(() -> service.run(stop::get));
        await(() -> checks.get() == 1);

        // WHEN the job idles and the clock moves past the next discovery time
        Thread.sleep(IDLE_POLL_INTERVAL.multipliedBy(3));
        assertThat(checks).hasValue(1);
        clock.advance(Duration.ofDays(2));

        // THEN the next pass checks the site again; the input file is loaded only once
        await(() -> checks.get() == 2);
        stop.set(true);
        job.join(Duration.ofSeconds(5));
        assertThat(job.isAlive()).isFalse();
        assertThat(loads).hasValue(1);
    }

    @Test
    void jobEndsWhenFetchFails() throws InterruptedException {
        // GIVEN a database that rejects every fetch
        repository.withSites(1);
        repository.failFetches();
        DiscoveryJobService service = service(domain -> DiscoveryResult.failed(null, null, "dns"), 10, 1, 10);

        // WHEN the job runs
        Thread job = Thread.ofVirtual().start(() -> service.run(() -> false));

        // THEN it ends by itself
        job.join(Duration.ofSeconds(5));
        assertThat(job.isAlive()).isFalse();
    }

    private DiscoveryJobService service(
            Checker checker, int fetchBatchSize, int concurrency, int maxConsecutiveDbErrors) {
        return service(checker, fetchBatchSize, concurrency, maxConsecutiveDbErrors, Clock.fixed(NOW, ZoneOffset.UTC));
    }

    private DiscoveryJobService service(
            Checker checker, int fetchBatchSize, int concurrency, int maxConsecutiveDbErrors, Clock clock) {
        DiscoveryProperties properties = new DiscoveryProperties(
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
                maxConsecutiveDbErrors,
                Duration.ofDays(30),
                Duration.ofDays(1),
                Duration.ofDays(7),
                Duration.ofDays(90),
                6,
                0.1,
                IDLE_POLL_INTERVAL,
                50);
        return new DefaultDiscoveryJobService(
                () -> {
                    loads.incrementAndGet();
                    return new LoadSummary(0, 0);
                },
                repository,
                discoveryOf(checker),
                (site, observation, discoveredAt, schedule) ->
                        repository.saveDiscovery(site.id(), observation.result(), discoveredAt, schedule),
                new DefaultDiscoverySchedulePolicy(properties, new MidpointRandom()),
                properties,
                clock);
    }

    @FunctionalInterface
    interface Checker {
        DiscoveryResult check(String domain) throws InterruptedException;
    }

    private static SiteDiscoveryService discoveryOf(Checker checker) {
        return site -> {
            DiscoveryResult result = checker.check(site.domain());
            return result.status() == DiscoveryStatus.SUCCESS
                    ? new SiteObservation(result, Optional.empty(), Optional.empty(), Optional.empty())
                    : SiteObservation.siteCheckFailed(result);
        };
    }

    private static OffsetDateTime at(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(5).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not met within 5 s");
            }
            Thread.sleep(10);
        }
    }

    private static final class MidpointRandom implements RandomGenerator {

        @Override
        public long nextLong() {
            throw new UnsupportedOperationException();
        }

        @Override
        public double nextDouble() {
            return 0.5;
        }
    }
}
