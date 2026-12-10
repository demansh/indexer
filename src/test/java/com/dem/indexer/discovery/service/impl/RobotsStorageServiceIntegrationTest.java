package com.dem.indexer.discovery.service.impl;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.RobotsFetchResult;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.service.interfaces.RobotsStorageService;
import com.dem.indexer.discovery.service.interfaces.SitemapStorageService;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"indexer.role=discovery", "indexer.discovery.user-agent=indexer-test"})
@Import({TestcontainersConfiguration.class, RobotsStorageServiceIntegrationTest.TestBeans.class})
class RobotsStorageServiceIntegrationTest {

    private static final Instant T1 = Instant.parse("2026-12-10T10:00:00Z");
    private static final MutableClock CLOCK = new MutableClock(T1);
    private static final String URL = "https://www.a.com/robots.txt";
    private static final String BODY = "User-agent: *\nDisallow: /private\n";
    private static final String BODY_SHA256 = "38ee13a89fd0de18fe5f1f192cb4179a600acc093eefb277f5a7f77660033e8f";
    private static final FoundSitemap SITEMAP =
            new FoundSitemap("https://www.a.com/sitemap.xml", SitemapSource.ROBOTS, SitemapKind.URLSET);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private RobotsStorageService service;

    @Autowired
    private SitemapStorageService sitemapStorageService;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private long siteId;

    @BeforeEach
    void createSite() {
        CLOCK.set(T1);
        dsl.deleteFrom(INDEX_PLAN).execute();
        siteId = dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "a.com")
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();
    }

    @Test
    void savingSuccessfulResultStoresBodyAndHash() {
        // GIVEN a site without robots.txt
        // WHEN a 200 result is saved
        service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, "\"v1\"", "lm1"));

        // THEN the body, its SHA-256 and the validators are stored, and fetched_at equals changed_at
        StoredRobots stored = service.fetch(siteId).orElseThrow();
        assertThat(stored.body()).isEqualTo(BODY);
        assertThat(stored.contentHash()).isEqualTo(BODY_SHA256);
        assertThat(stored.httpStatus()).isEqualTo(200);
        assertThat(stored.etag()).isEqualTo("\"v1\"");
        assertThat(stored.lastModified()).isEqualTo("lm1");
        assertThat(stored.fetchedAt().toInstant()).isEqualTo(T1);
        assertThat(stored.changedAt().toInstant()).isEqualTo(T1);
    }

    @Test
    void savingSameBodyAgainMovesOnlyFetchedAt() {
        // GIVEN a stored 200 result
        service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, null, null));

        // WHEN the same body is saved later
        Instant t2 = advance();
        service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, null, null));

        // THEN fetched_at moves and changed_at is kept
        StoredRobots stored = service.fetch(siteId).orElseThrow();
        assertThat(stored.fetchedAt().toInstant()).isEqualTo(t2);
        assertThat(stored.changedAt().toInstant()).isEqualTo(T1);
    }

    @Test
    void savingDifferentBodyMovesBothTimes() {
        // GIVEN a stored 200 result
        service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, null, null));

        // WHEN another body is saved later
        Instant t2 = advance();
        service.save(siteId, RobotsFetchResult.response(URL, 200, "User-agent: *\n", false, null, null));

        // THEN both times move
        assertTimes(t2, t2);
    }

    @Test
    void savingDifferentStatusMovesBothTimes() {
        // GIVEN a stored 404 result
        service.save(siteId, RobotsFetchResult.response(URL, 404, null, false, null, null));

        // WHEN a 410 result is saved later
        Instant t2 = advance();
        service.save(siteId, RobotsFetchResult.response(URL, 410, null, false, null, null));

        // THEN both times move
        assertTimes(t2, t2);
    }

    @Test
    void confirmingNotModifiedMovesOnlyFetchedAtAndUpdatesValidators() {
        // GIVEN a stored 200 result with validators
        service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, "\"v1\"", "lm1"));

        // WHEN 304 is confirmed later with new validators
        Instant t2 = advance();
        boolean confirmed = service.confirmNotModified(siteId, "\"v2\"", "lm2");

        // THEN fetched_at and the validators change and the content and changed_at are kept
        StoredRobots stored = service.fetch(siteId).orElseThrow();
        assertThat(confirmed).isTrue();
        assertThat(stored.etag()).isEqualTo("\"v2\"");
        assertThat(stored.lastModified()).isEqualTo("lm2");
        assertThat(stored.body()).isEqualTo(BODY);
        assertThat(stored.contentHash()).isEqualTo(BODY_SHA256);
        assertTimes(t2, T1);
    }

    @Test
    void confirmingNotModifiedForSiteWithoutRobotsReturnsFalse() {
        // GIVEN a site without robots.txt
        // WHEN 304 is confirmed
        // THEN nothing is stored
        assertThat(service.confirmNotModified(siteId, "\"v2\"", "lm2")).isFalse();
        assertThat(service.fetch(siteId)).isEmpty();
    }

    @Test
    void notFoundResultIsStoredWithoutBody() {
        // GIVEN a site without robots.txt
        // WHEN a 404 result is saved
        service.save(siteId, RobotsFetchResult.response(URL, 404, "<html>not found</html>", false, null, null));

        // THEN it is stored without a body
        StoredRobots stored = service.fetch(siteId).orElseThrow();
        assertThat(stored.httpStatus()).isEqualTo(404);
        assertThat(stored.body()).isNull();
        assertThat(stored.contentHash()).isNull();
    }

    @Test
    void fetchErrorIsStoredWithoutBody() {
        // GIVEN a site with a stored 200 result
        service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, "\"v1\"", "lm1"));

        // WHEN a fetch error is saved later
        Instant t2 = advance();
        service.save(siteId, RobotsFetchResult.error(URL, "connect timed out"));

        // THEN the error replaces the body and the validators and both times move
        StoredRobots stored = service.fetch(siteId).orElseThrow();
        assertThat(stored.httpStatus()).isNull();
        assertThat(stored.fetchError()).isEqualTo("connect timed out");
        assertThat(stored.body()).isNull();
        assertThat(stored.contentHash()).isNull();
        assertThat(stored.etag()).isNull();
        assertTimes(t2, t2);
    }

    @Test
    void needsRefreshFollowsMaxAge() {
        // GIVEN a site with robots.txt saved now
        assertThat(service.needsRefresh(siteId)).isTrue();
        service.save(siteId, RobotsFetchResult.response(URL, 404, null, false, null, null));

        // WHEN the clock reaches max-age and then passes it
        CLOCK.set(T1.plus(Duration.ofHours(24)));
        boolean atMaxAge = service.needsRefresh(siteId);
        CLOCK.set(T1.plus(Duration.ofHours(24)).plusSeconds(1));
        boolean pastMaxAge = service.needsRefresh(siteId);

        // THEN only the stored robots.txt older than max-age needs a refresh
        assertThat(atMaxAge).isFalse();
        assertThat(pastMaxAge).isTrue();
    }

    @Test
    void failedOuterTransactionRollsBackRobotsAndSitemaps() {
        // GIVEN a site without robots.txt and sitemaps
        TransactionTemplate transaction = new TransactionTemplate(transactionManager);

        // WHEN robots.txt and sitemaps are saved in an outer transaction that then fails
        assertThatThrownBy(() -> transaction.executeWithoutResult(status -> {
                    service.save(siteId, RobotsFetchResult.response(URL, 200, BODY, false, null, null));
                    sitemapStorageService.merge(siteId, List.of(SITEMAP));
                    throw new IllegalStateException("site result failed");
                }))
                .isInstanceOf(IllegalStateException.class);

        // THEN neither is stored
        assertThat(service.fetch(siteId)).isEmpty();
        assertThat(sitemapStorageService.fetch(siteId)).isEmpty();
    }

    private void assertTimes(Instant fetchedAt, Instant changedAt) {
        StoredRobots stored = service.fetch(siteId).orElseThrow();
        assertThat(stored.fetchedAt().toInstant()).isEqualTo(fetchedAt);
        assertThat(stored.changedAt().toInstant()).isEqualTo(changedAt);
    }

    private static Instant advance() {
        CLOCK.advance(Duration.ofHours(1));
        return CLOCK.instant();
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class TestBeans {

        @Bean
        @Primary
        Clock testClock() {
            return CLOCK;
        }
    }
}
