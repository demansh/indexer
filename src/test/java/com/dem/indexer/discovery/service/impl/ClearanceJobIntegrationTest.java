package com.dem.indexer.discovery.service.impl;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.tables.records.IndexPlanRecord;
import com.dem.indexer.discovery.model.ClearanceSummary;
import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import com.dem.indexer.discovery.service.interfaces.ClearanceJobService;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Optional;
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
            "indexer.clearance.user-agent=indexer-test",
            "indexer.clearance.headers-timeout=1s",
            "indexer.clearance.body-read-timeout=1s",
            "indexer.clearance.fetch-batch-size=2",
            "indexer.clearance.concurrency=3",
            "indexer.clearance.shutdown-grace-period=200ms"
        })
@Import({TestcontainersConfiguration.class, ClearanceJobIntegrationTest.MockCandidates.class})
class ClearanceJobIntegrationTest {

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
    private ClearanceJobService service;

    @DynamicPropertySource
    static void inputFile(DynamicPropertyRegistry registry) {
        registry.add("indexer.clearance.input-file", () -> INPUT_FILE.toUri().toString());
    }

    @AfterAll
    static void stopSites() {
        List.of(HEALTHY_SITE, DOWN_SITE, SLOW_SITE).forEach(MockSite::close);
    }

    @BeforeEach
    void clearIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
    }

    @Test
    void recordsResultOfEverySiteAndSecondRunChecksNothing() {
        // GIVEN two healthy sites, a 503 site, a site slower than the headers timeout and a domain with no candidates
        // WHEN the job runs
        ClearanceSummary summary = service.run(() -> false);

        // THEN every row has a status that matches the mock setup
        assertThat(summary.completed()).isTrue();
        assertThat(summary.succeeded()).isEqualTo(2);
        assertThat(summary.failed()).isEqualTo(3);
        assertThat(row("localhost"))
                .satisfies(
                        row -> assertSuccess(row, HEALTHY_SITE.root("localhost").toString()));
        assertThat(row("127.0.0.1"))
                .satisfies(
                        row -> assertSuccess(row, HEALTHY_SITE.root("127.0.0.1").toString()));
        assertThat(row("down.test")).satisfies(row -> assertFailure(row, "http_503"));
        assertThat(row("slow.test")).satisfies(row -> assertFailure(row, "timeout"));
        assertThat(row("unknown.test")).satisfies(row -> assertFailure(row, "dns"));

        // WHEN the job runs again on the same file
        int requestsBefore = requestCount();
        ClearanceSummary second = service.run(() -> false);

        // THEN no rows are added and no site is checked again
        assertThat(second.processed()).isZero();
        assertThat(dsl.fetchCount(INDEX_PLAN)).isEqualTo(5);
        assertThat(requestCount()).isEqualTo(requestsBefore);
    }

    @Test
    void siteInFlightAfterGracePeriodStaysPending() {
        // GIVEN a slow site whose response takes longer than the shutdown grace period
        int slowRequestsBefore = SLOW_SITE.requests().size();

        // WHEN shutdown is requested once the slow site has been requested
        ClearanceSummary summary = service.run(() -> SLOW_SITE.requests().size() > slowRequestsBefore);

        // THEN the slow site stays pending and the run is not complete
        assertThat(summary.completed()).isFalse();
        assertThat(row("slow.test").getClearanceStatus()).isNull();
        assertThat(row("slow.test").getLastClearanceAt()).isNull();
    }

    private IndexPlanRecord row(String domain) {
        return dsl.selectFrom(INDEX_PLAN).where(INDEX_PLAN.DOMAIN.eq(domain)).fetchSingle();
    }

    private static void assertSuccess(IndexPlanRecord row, String canonicalUrl) {
        assertThat(row.getClearanceStatus()).isEqualTo("success");
        assertThat(row.getCanonicalUrl()).isEqualTo(canonicalUrl);
        assertThat(row.getRobotsTxtUrl()).isEqualTo(canonicalUrl + "robots.txt");
        assertThat(row.getLastClearanceAt()).isNotNull();
    }

    private static void assertFailure(IndexPlanRecord row, String error) {
        assertThat(row.getClearanceStatus()).isEqualTo("failed");
        assertThat(row.getClearanceError()).isEqualTo(error);
        assertThat(row.getLastClearanceAt()).isNotNull();
    }

    private static int requestCount() {
        return HEALTHY_SITE.requests().size()
                + DOWN_SITE.requests().size()
                + SLOW_SITE.requests().size();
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
            Path file = Files.createTempFile("clearance-", ".txt");
            file.toFile().deleteOnExit();
            return Files.write(file, List.of(domains));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create the clearance input file", e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class MockCandidates {

        @Bean
        @Primary
        CandidateUrlStrategy mockCandidateUrlStrategy() {
            return domain -> List.of(Optional.ofNullable(CANDIDATES.get(domain))
                    .orElseThrow(() -> new IllegalArgumentException("no candidates for " + domain)));
        }
    }
}
