package com.dem.indexer.discovery.service.impl;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static com.dem.indexer.db.Tables.SITE_ROBOTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredSitemap;
import com.dem.indexer.db.tables.records.IndexPlanRecord;
import com.dem.indexer.db.tables.records.SiteRobotsRecord;
import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import com.dem.indexer.discovery.model.FailedStep;
import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import com.dem.indexer.discovery.service.interfaces.DiscoveryJobService;
import com.dem.indexer.discovery.service.interfaces.IndexPlanLoadService;
import com.dem.indexer.discovery.service.interfaces.SitemapStorageService;
import java.io.IOException;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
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
            "indexer.discovery.user-agent=indexer-test/1.0",
            "indexer.discovery.headers-timeout=1s",
            "indexer.discovery.body-read-timeout=1s",
            "indexer.discovery.concurrency=1"
        })
@Import({TestcontainersConfiguration.class, DiscoveryFlowIntegrationTest.TestBeans.class})
class DiscoveryFlowIntegrationTest {

    private static final String WITH_SITEMAP = "localhost";
    private static final String WITHOUT_SITEMAP = "127.0.0.1";
    private static final String ETAG = "\"robots-v1\"";
    private static final Instant NOW = Instant.parse("2026-12-10T10:00:00Z");
    private static final Duration AFTER_RECHECK = Duration.ofDays(40);
    private static final MutableClock CLOCK = new MutableClock(NOW);
    private static final AtomicBoolean HOMEPAGE_DOWN = new AtomicBoolean();
    private static final AtomicBoolean FAIL_SITEMAP_SAVES = new AtomicBoolean();
    private static final MockSite SITE_WITH_SITEMAP = MockSite.start()
            .on("/", exchange -> {
                if (HOMEPAGE_DOWN.get()) {
                    MockSite.respond(exchange, 503, "text/plain", "down");
                    return;
                }
                MockSite.respond(exchange, 200, "text/html", "<html><body>hi</body></html>");
            })
            .on("/robots.txt", exchange -> {
                exchange.getResponseHeaders().add("ETag", ETAG);
                if (ETAG.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                    exchange.sendResponseHeaders(304, -1);
                    exchange.close();
                    return;
                }
                MockSite.respond(exchange, 200, "text/plain", "User-agent: *\nDisallow:\nSitemap: /main-sitemap.xml\n");
            })
            .on("/main-sitemap.xml", exchange -> MockSite.respond(exchange, 200, "application/xml", MockSite.URLSET));
    private static final MockSite SITE_WITHOUT_SITEMAP =
            MockSite.start().html("/").robotsTxt();
    private static final Map<String, URI> CANDIDATES = Map.of(
            WITH_SITEMAP, SITE_WITH_SITEMAP.root(WITH_SITEMAP),
            WITHOUT_SITEMAP, SITE_WITHOUT_SITEMAP.root(WITHOUT_SITEMAP));
    private static final Path INPUT_FILE = createInputFile(WITH_SITEMAP, WITHOUT_SITEMAP);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private DiscoveryJobService service;

    @Autowired
    private IndexPlanLoadService loadService;

    @Autowired
    private SitemapStorageService sitemapStorageService;

    @DynamicPropertySource
    static void inputFile(DynamicPropertyRegistry registry) {
        registry.add("indexer.discovery.input-file", () -> INPUT_FILE.toUri().toString());
    }

    @AfterAll
    static void stopSites() {
        List.of(SITE_WITH_SITEMAP, SITE_WITHOUT_SITEMAP).forEach(MockSite::close);
    }

    @BeforeEach
    void resetState() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        loadService.load();
        CLOCK.set(NOW);
        HOMEPAGE_DOWN.set(false);
        FAIL_SITEMAP_SAVES.set(false);
    }

    @Test
    void savesStatusRobotsAndSitemapsAndDeletesSitemapsOfSiteWithoutOne() {
        // GIVEN a site whose robots.txt declares a sitemap and a site without any sitemap but with an earlier one
        long withoutSitemapId = id(WITHOUT_SITEMAP);
        sitemapStorageService.merge(
                withoutSitemapId,
                List.of(new FoundSitemap(
                        SITE_WITHOUT_SITEMAP.root(WITHOUT_SITEMAP) + "old.xml",
                        SitemapSource.GUESSED,
                        SitemapKind.URLSET)));

        // WHEN a pass runs
        DiscoveryPassSummary summary = service.runPass(() -> false);

        // THEN the first site succeeds with its robots row and sitemap
        assertThat(summary.succeeded()).isEqualTo(1);
        assertThat(summary.failedAt(FailedStep.SITEMAP)).isEqualTo(1);
        String root = SITE_WITH_SITEMAP.root(WITH_SITEMAP).toString();
        assertThat(row(WITH_SITEMAP).getDiscoveryStatus()).isEqualTo("success");
        assertThat(row(WITH_SITEMAP).getRobotsTxtUrl()).isEqualTo(root + "robots.txt");
        assertThat(robots(WITH_SITEMAP)).hasValueSatisfying(robots -> {
            assertThat(robots.getHttpStatus()).isEqualTo(200);
            assertThat(robots.getEtag()).isEqualTo(ETAG);
            assertThat(robots.getBody()).contains("Sitemap: /main-sitemap.xml");
        });
        assertThat(sitemaps(WITH_SITEMAP))
                .extracting(StoredSitemap::url, StoredSitemap::source, StoredSitemap::kind)
                .containsExactly(tuple(root + "main-sitemap.xml", SitemapSource.ROBOTS, SitemapKind.URLSET));

        // AND the second site fails with no_sitemap, keeps its robots row and loses the earlier sitemap
        assertThat(row(WITHOUT_SITEMAP).getDiscoveryStatus()).isEqualTo("failed");
        assertThat(row(WITHOUT_SITEMAP).getDiscoveryError()).isEqualTo("no_sitemap");
        assertThat(robots(WITHOUT_SITEMAP))
                .hasValueSatisfying(robots -> assertThat(robots.getHttpStatus()).isEqualTo(200));
        assertThat(sitemaps(WITHOUT_SITEMAP)).isEmpty();
    }

    @Test
    void siteCheckFailureOnRecheckKeepsRobotsAndSitemaps() {
        // GIVEN a site discovered successfully whose homepage is down at the re-check
        service.runPass(() -> false);
        SiteRobotsRecord robotsBefore = robots(WITH_SITEMAP).orElseThrow();
        List<StoredSitemap> sitemapsBefore = sitemaps(WITH_SITEMAP);
        HOMEPAGE_DOWN.set(true);
        CLOCK.advance(AFTER_RECHECK);

        // WHEN the next pass runs
        DiscoveryPassSummary summary = service.runPass(() -> false);

        // THEN the site fails at the site check and keeps its robots row and sitemaps
        assertThat(summary.failedAt(FailedStep.SITE)).isEqualTo(1);
        assertThat(row(WITH_SITEMAP).getDiscoveryError()).isEqualTo("http_503");
        assertThat(robots(WITH_SITEMAP)).contains(robotsBefore);
        assertThat(sitemaps(WITH_SITEMAP)).isEqualTo(sitemapsBefore);
    }

    @Test
    void recheckSendsConditionalRobotsRequestAndKeepsSitemapRowIds() {
        // GIVEN a site discovered successfully
        service.runPass(() -> false);
        List<StoredSitemap> sitemapsBefore = sitemaps(WITH_SITEMAP);
        SiteRobotsRecord robotsBefore = robots(WITH_SITEMAP).orElseThrow();
        int requestsBefore = SITE_WITH_SITEMAP.requests().size();
        CLOCK.advance(AFTER_RECHECK);

        // WHEN the next pass runs after recheck-after
        DiscoveryPassSummary summary = service.runPass(() -> false);

        // THEN robots.txt is requested with its ETag, the 304 moves fetched_at and every sitemap row keeps its id
        assertThat(summary.succeeded()).isEqualTo(1);
        assertThat(SITE_WITH_SITEMAP
                        .requests()
                        .subList(requestsBefore, SITE_WITH_SITEMAP.requests().size()))
                .filteredOn(request -> request.path().equals("/robots.txt"))
                .singleElement()
                .satisfies(request -> assertThat(request.ifNoneMatch()).isEqualTo(ETAG));
        assertThat(robots(WITH_SITEMAP)).hasValueSatisfying(robots -> {
            assertThat(robots.getFetchedAt()).isAfter(robotsBefore.getFetchedAt());
            assertThat(robots.getBody()).isEqualTo(robotsBefore.getBody());
            assertThat(robots.getChangedAt()).isEqualTo(robotsBefore.getChangedAt());
        });
        assertThat(sitemaps(WITH_SITEMAP))
                .extracting(StoredSitemap::id)
                .containsExactlyElementsOf(
                        sitemapsBefore.stream().map(StoredSitemap::id).toList());
        assertThat(row(WITH_SITEMAP).getDiscoveryStatus()).isEqualTo("success");
    }

    @Test
    void failureWhileSavingSitemapsRollsBackRobotsAndResult() {
        // GIVEN saving sitemaps fails
        FAIL_SITEMAP_SAVES.set(true);

        // WHEN a pass runs
        DiscoveryPassSummary summary = service.runPass(() -> false);

        // THEN neither the result nor the robots row of any site is saved
        assertThat(summary.leftPending()).isEqualTo(2);
        assertThat(row(WITH_SITEMAP).getDiscoveryStatus()).isNull();
        assertThat(row(WITHOUT_SITEMAP).getDiscoveryStatus()).isNull();
        assertThat(dsl.fetchCount(SITE_ROBOTS)).isZero();
    }

    private long id(String domain) {
        return row(domain).getId();
    }

    private IndexPlanRecord row(String domain) {
        return dsl.selectFrom(INDEX_PLAN).where(INDEX_PLAN.DOMAIN.eq(domain)).fetchSingle();
    }

    private Optional<SiteRobotsRecord> robots(String domain) {
        return dsl.selectFrom(SITE_ROBOTS)
                .where(SITE_ROBOTS.INDEX_PLAN_ID.eq(id(domain)))
                .fetchOptional();
    }

    private List<StoredSitemap> sitemaps(String domain) {
        return sitemapStorageService.fetch(id(domain));
    }

    private static Path createInputFile(String... domains) {
        try {
            Path file = Files.createTempFile("discovery-flow-", ".txt");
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
            return domain -> List.of(Optional.ofNullable(CANDIDATES.get(domain))
                    .orElseThrow(() -> new IllegalArgumentException("no candidates for " + domain)));
        }

        @Bean
        @Primary
        SitemapStorageService failingSitemapStorageService(DefaultSitemapStorageService delegate) {
            return new SitemapStorageService() {
                @Override
                public void merge(long indexPlanId, List<FoundSitemap> sitemaps) {
                    if (FAIL_SITEMAP_SAVES.get()) {
                        throw new IllegalStateException("sitemap save failed on purpose");
                    }
                    delegate.merge(indexPlanId, sitemaps);
                }

                @Override
                public List<StoredSitemap> fetch(long indexPlanId) {
                    return delegate.fetch(indexPlanId);
                }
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
