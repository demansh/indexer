package com.dem.indexer.discovery.service.impl;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.tables.records.IndexPlanRecord;
import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import com.dem.indexer.discovery.service.interfaces.DiscoveryJobService;
import com.dem.indexer.discovery.service.interfaces.IndexPlanLoadService;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.random.RandomGenerator;
import org.jooq.DSLContext;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

@SpringBootTest(
        properties = {
            "indexer.role=discovery",
            "indexer.discovery.user-agent=indexer-test",
            "indexer.discovery.headers-timeout=1s",
            "indexer.discovery.body-read-timeout=1s",
            "indexer.discovery.fetch-batch-size=2",
            "indexer.discovery.concurrency=1",
            "indexer.discovery.shutdown-grace-period=200ms",
            "indexer.discovery.idle-poll-interval=100ms"
        })
@Import({TestcontainersConfiguration.class, DiscoveryJobIntegrationTest.TestBeans.class})
class DiscoveryJobIntegrationTest {

    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final List<String> CHECKED = new CopyOnWriteArrayList<>();
    private static final MockSite HEALTHY_SITE = MockSite.start().healthy();
    private static final MockSite DOWN_SITE =
            MockSite.start().on("/", exchange -> MockSite.respond(exchange, 503, "text/plain", "down"));
    private static final MockSite SLOW_SITE = MockSite.start().on("/", exchange -> {
        sleep(Duration.ofSeconds(3));
        MockSite.respond(exchange, 200, "text/html", "<html></html>");
    });
    private static final Map<String, URI> CANDIDATES = Map.of(
            "localhost", HEALTHY_SITE.root("localhost"),
            "127.0.0.1", HEALTHY_SITE.root("127.0.0.1"),
            "down.test", DOWN_SITE.root("localhost"),
            "slow.test", SLOW_SITE.root("localhost"));
    private static final Path INPUT_FILE =
            createInputFile("localhost", "127.0.0.1", "down.test", "slow.test", "unknown.test");

    @Autowired
    private DSLContext dsl;

    @Autowired
    private DiscoveryJobService service;

    @Autowired
    private IndexPlanLoadService loadService;

    @Autowired
    private IndexPlanRepository repository;

    @DynamicPropertySource
    static void inputFile(DynamicPropertyRegistry registry) {
        registry.add("indexer.discovery.input-file", () -> INPUT_FILE.toUri().toString());
    }

    @AfterAll
    static void stopSites() {
        List.of(HEALTHY_SITE, DOWN_SITE, SLOW_SITE).forEach(MockSite::close);
    }

    @BeforeEach
    void resetIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        loadService.load();
        CLOCK.set(NOW);
        CHECKED.clear();
    }

    @Test
    void recordsResultOfEverySiteWithScheduleAndSecondPassChecksNothing() {
        // GIVEN two healthy sites, a 503 site, a site slower than the headers timeout and a domain with no candidates
        // WHEN a pass runs
        DiscoveryPassSummary summary = service.runPass(() -> false);

        // THEN every row has a status and a next time that match the mock setup
        assertThat(summary.completed()).isTrue();
        assertThat(summary.succeeded()).isEqualTo(2);
        assertThat(summary.failed()).isEqualTo(3);
        assertThat(row("localhost"))
                .satisfies(
                        row -> assertSuccess(row, HEALTHY_SITE.root("localhost").toString()));
        assertThat(row("127.0.0.1"))
                .satisfies(
                        row -> assertSuccess(row, HEALTHY_SITE.root("127.0.0.1").toString()));
        assertThat(row("down.test")).satisfies(row -> assertFailure(row, "http_503", Duration.ofDays(1)));
        assertThat(row("slow.test")).satisfies(row -> assertFailure(row, "timeout", Duration.ofDays(1)));
        assertThat(row("unknown.test")).satisfies(row -> assertFailure(row, "dns", Duration.ofDays(7)));

        // WHEN another pass runs at the same time
        int requestsBefore = requestCount();
        DiscoveryPassSummary second = service.runPass(() -> false);

        // THEN no site is checked again
        assertThat(second.processed()).isZero();
        assertThat(requestCount()).isEqualTo(requestsBefore);
    }

    @Test
    void processesNeverAttemptedRowsFirstThenOverdueOnesAndSkipsLaterAndRetiredOnes() {
        // GIVEN two overdue rows, a row due later, a retired row and one never attempted
        schedule("down.test", "failed", "http_503", at(NOW.minus(Duration.ofHours(1))), 1);
        schedule("localhost", "success", null, at(NOW.minus(Duration.ofDays(3))), 0);
        schedule("127.0.0.1", "success", null, at(NOW.plus(Duration.ofHours(1))), 0);
        schedule("slow.test", "failed", "timeout", null, 6);

        // WHEN a pass runs one site at a time with fetch batches of two
        DiscoveryPassSummary summary = service.runPass(() -> false);

        // THEN the never-attempted row goes first, then the overdue ones from the oldest; each is checked once
        assertThat(CHECKED).containsExactly("unknown.test", "localhost", "down.test");
        assertThat(summary.processed()).isEqualTo(3);
        assertThat(row("127.0.0.1").getLastDiscoveryAt()).isEqualTo(at(NOW.minus(Duration.ofDays(1))));
        assertThat(row("slow.test").getNextDiscoveryAt()).isNull();
    }

    @Test
    void idleJobPicksUpRowInNextPassAfterClockMovesPastNextTime() throws InterruptedException {
        // GIVEN a job that has checked every site and is idle
        AtomicBoolean stop = new AtomicBoolean();
        Thread job = Thread.ofVirtual().start(() -> service.run(stop::get));
        try {
            await(() -> CHECKED.size() == 5);
            Thread.sleep(300);
            assertThat(CHECKED).hasSize(5);

            // WHEN the clock moves past the next time of the transient failures
            CLOCK.advance(Duration.ofDays(1).plusMinutes(1));

            // THEN the next pass checks those rows again
            await(() -> CHECKED.size() == 7);
            assertThat(CHECKED.subList(5, 7)).containsExactlyInAnyOrder("down.test", "slow.test");
        } finally {
            stop.set(true);
            job.join(Duration.ofSeconds(10));
        }
        assertThat(job.isAlive()).isFalse();
    }

    @Test
    void failedRecheckOfSuccessfulRowKeepsUrls() {
        // GIVEN a site that passed discovery earlier and is due for a re-check, but now answers 503
        dsl.update(INDEX_PLAN)
                .set(INDEX_PLAN.CANONICAL_URL, "https://www.down.test/")
                .set(INDEX_PLAN.ROBOTS_TXT_URL, "https://www.down.test/robots.txt")
                .where(INDEX_PLAN.DOMAIN.eq("down.test"))
                .execute();
        schedule("down.test", "success", null, at(NOW.minus(Duration.ofMinutes(1))), 0);

        // WHEN a pass runs
        service.runPass(() -> false);

        // THEN the row is failed but keeps its URLs
        IndexPlanRecord row = row("down.test");
        assertThat(row.getDiscoveryStatus()).isEqualTo("failed");
        assertThat(row.getDiscoveryError()).isEqualTo("http_503");
        assertThat(row.getDiscoveryFailures()).isEqualTo(1);
        assertThat(row.getCanonicalUrl()).isEqualTo("https://www.down.test/");
        assertThat(row.getRobotsTxtUrl()).isEqualTo("https://www.down.test/robots.txt");
    }

    @Test
    void earlyRecheckMakesRowDueAtOnceAndDoesNotReviveRetiredRow() {
        // GIVEN a pass that has checked every site and one site retired since
        service.runPass(() -> false);
        schedule("slow.test", "failed", "timeout", null, 6);
        CHECKED.clear();

        // WHEN early re-checks are requested for a healthy site and the retired one
        boolean healthyRequested =
                repository.requestEarlyRecheck(row("localhost").getId(), OffsetDateTime.now(CLOCK));
        boolean retiredRequested =
                repository.requestEarlyRecheck(row("slow.test").getId(), OffsetDateTime.now(CLOCK));
        CLOCK.advance(Duration.ofSeconds(1));
        service.runPass(() -> false);

        // THEN the healthy site is checked in the next pass and the retired one is not
        assertThat(healthyRequested).isTrue();
        assertThat(retiredRequested).isFalse();
        assertThat(CHECKED).containsExactly("localhost");
        assertThat(row("slow.test").getNextDiscoveryAt()).isNull();
    }

    @Test
    void siteInFlightAfterGracePeriodStaysDue() {
        // GIVEN a slow site whose response takes longer than the shutdown grace period
        int slowRequestsBefore = SLOW_SITE.requests().size();

        // WHEN shutdown is requested once the slow site has been requested
        DiscoveryPassSummary summary =
                service.runPass(() -> SLOW_SITE.requests().size() > slowRequestsBefore);

        // THEN the slow site stays never attempted and the pass is not complete
        assertThat(summary.completed()).isFalse();
        assertThat(row("slow.test").getDiscoveryStatus()).isNull();
        assertThat(row("slow.test").getLastDiscoveryAt()).isNull();
        assertThat(row("slow.test").getNextDiscoveryAt()).isNull();
    }

    private void schedule(String domain, String status, String error, OffsetDateTime nextDiscoveryAt, int failures) {
        dsl.update(INDEX_PLAN)
                .set(INDEX_PLAN.DISCOVERY_STATUS, status)
                .set(INDEX_PLAN.DISCOVERY_ERROR, error)
                .set(INDEX_PLAN.LAST_DISCOVERY_AT, at(NOW.minus(Duration.ofDays(1))))
                .set(INDEX_PLAN.NEXT_DISCOVERY_AT, nextDiscoveryAt)
                .set(INDEX_PLAN.DISCOVERY_FAILURES, failures)
                .where(INDEX_PLAN.DOMAIN.eq(domain))
                .execute();
    }

    private IndexPlanRecord row(String domain) {
        return dsl.selectFrom(INDEX_PLAN).where(INDEX_PLAN.DOMAIN.eq(domain)).fetchSingle();
    }

    private static void assertSuccess(IndexPlanRecord row, String canonicalUrl) {
        assertThat(row.getDiscoveryStatus()).isEqualTo("success");
        assertThat(row.getCanonicalUrl()).isEqualTo(canonicalUrl);
        assertThat(row.getRobotsTxtUrl()).isEqualTo(canonicalUrl + "robots.txt");
        assertThat(row.getLastDiscoveryAt()).isEqualTo(at(NOW));
        assertThat(row.getNextDiscoveryAt()).isEqualTo(at(NOW.plus(Duration.ofDays(30))));
        assertThat(row.getDiscoveryFailures()).isZero();
    }

    private static void assertFailure(IndexPlanRecord row, String error, Duration retryAfter) {
        assertThat(row.getDiscoveryStatus()).isEqualTo("failed");
        assertThat(row.getDiscoveryError()).isEqualTo(error);
        assertThat(row.getLastDiscoveryAt()).isEqualTo(at(NOW));
        assertThat(row.getNextDiscoveryAt()).isEqualTo(at(NOW.plus(retryAfter)));
        assertThat(row.getDiscoveryFailures()).isEqualTo(1);
    }

    private static OffsetDateTime at(Instant instant) {
        return OffsetDateTime.ofInstant(instant, ZoneOffset.UTC);
    }

    private static int requestCount() {
        return HEALTHY_SITE.requests().size()
                + DOWN_SITE.requests().size()
                + SLOW_SITE.requests().size();
    }

    private static void await(BooleanSupplier condition) throws InterruptedException {
        long deadline = System.nanoTime() + Duration.ofSeconds(15).toNanos();
        while (!condition.getAsBoolean()) {
            if (System.nanoTime() > deadline) {
                throw new AssertionError("condition not met within 15 s");
            }
            Thread.sleep(20);
        }
    }

    private static void sleep(Duration duration) {
        try {
            Thread.sleep(duration);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static Path createInputFile(String... domains) {
        try {
            Path file = Files.createTempFile("discovery-", ".txt");
            file.toFile().deleteOnExit();
            return Files.write(file, List.of(domains));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create the discovery input file", e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {

        @Bean
        @Primary
        CandidateUrlStrategy mockCandidateUrlStrategy() {
            return domain -> {
                CHECKED.add(domain);
                return List.of(Optional.ofNullable(CANDIDATES.get(domain))
                        .orElseThrow(() -> new IllegalArgumentException("no candidates for " + domain)));
            };
        }

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }

        @Bean
        @Primary
        RandomGenerator midpointRandom() {
            return new RandomGenerator() {
                @Override
                public long nextLong() {
                    throw new UnsupportedOperationException();
                }

                @Override
                public double nextDouble() {
                    return 0.5;
                }
            };
        }
    }
}
