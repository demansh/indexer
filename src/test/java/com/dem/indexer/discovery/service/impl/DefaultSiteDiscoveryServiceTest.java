package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.RobotsFetchResult;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.model.FailedStep;
import com.dem.indexer.discovery.model.Homepage;
import com.dem.indexer.discovery.model.RobotsRules;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import com.dem.indexer.discovery.model.SiteCheckOutcome;
import com.dem.indexer.discovery.model.SiteObservation;
import com.dem.indexer.discovery.model.SitemapFinderResult;
import com.dem.indexer.discovery.service.interfaces.RobotsStepService;
import com.dem.indexer.discovery.service.interfaces.RobotsStorageService;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import com.dem.indexer.discovery.service.interfaces.SitemapFinderService;
import java.nio.charset.StandardCharsets;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

class DefaultSiteDiscoveryServiceTest {

    private static final String ROOT = "https://www.site.test/";
    private static final String ROBOTS_URL = ROOT + "robots.txt";
    private static final DueSite SITE = new DueSite(7, "site.test", OffsetDateTime.now(ZoneOffset.UTC), 0);
    private static final Homepage HOMEPAGE = new Homepage(ROOT, "<html></html>".getBytes(StandardCharsets.UTF_8));
    private static final FoundSitemap SITEMAP =
            new FoundSitemap(ROOT + "sitemap.xml", SitemapSource.ROBOTS, SitemapKind.URLSET);
    private static final OffsetDateTime FETCHED_AT = OffsetDateTime.of(2026, 12, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    private static final StoredRobots STORED = new StoredRobots(
            7, ROBOTS_URL, 200, null, "User-agent: *", false, "hash", "\"e\"", null, FETCHED_AT, FETCHED_AT);

    private final DefaultRobotsRulesService rulesService =
            new DefaultRobotsRulesService(DefaultRobotsRulesServiceTest.properties("indexer-bot/1", 50));
    private final RobotsStepOutcome robotsSuccess = RobotsStepOutcome.success(
            RobotsFetchResult.response(ROBOTS_URL, 200, "User-agent: *", false, null, null),
            rulesService.parse(ROBOTS_URL, "User-agent: *"));
    private final AtomicReference<Optional<StoredRobots>> storedPassedToStep = new AtomicReference<>();
    private final AtomicReference<Optional<Homepage>> homepagePassedToFinder = new AtomicReference<>();

    @Test
    void failedSiteCheckEndsTheSiteBeforeOtherSteps() throws InterruptedException {
        // GIVEN a site check that fails with dns
        DefaultSiteDiscoveryService service =
                service(domain -> SiteCheckOutcome.failed("dns"), failingRobotsStep(), failingFinder());

        // WHEN the site is discovered
        SiteObservation observation = service.discover(SITE);

        // THEN it fails at the site step and no other step ran
        assertThat(observation.result()).isEqualTo(DiscoveryResult.failed(null, null, "dns"));
        assertThat(observation.failedStep()).contains(FailedStep.SITE);
        assertThat(observation.robots()).isEmpty();
        assertThat(observation.sitemaps()).isEmpty();
    }

    @Test
    void failedRobotsStepKeepsCanonicalUrlAndObservedRobots() throws InterruptedException {
        // GIVEN a robots.txt step failing with robots_http_404
        RobotsStepOutcome notFound = RobotsStepOutcome.failed(
                RobotsFetchResult.response(ROBOTS_URL, 404, null, false, null, null), "robots_http_404");
        DefaultSiteDiscoveryService service = service(
                domain -> SiteCheckOutcome.success(ROOT, HOMEPAGE), recordingRobotsStep(notFound), failingFinder());

        // WHEN the site is discovered
        SiteObservation observation = service.discover(SITE);

        // THEN it fails at the robots step with the canonical URL and the observed robots.txt, and the stored copy
        // was passed to the step
        assertThat(observation.result()).isEqualTo(DiscoveryResult.failed(ROOT, null, "robots_http_404"));
        assertThat(observation.failedStep()).contains(FailedStep.ROBOTS);
        assertThat(observation.robots()).contains(notFound);
        assertThat(observation.sitemaps()).isEmpty();
        assertThat(storedPassedToStep.get()).contains(STORED);
    }

    @Test
    void emptySitemapListFailsWithNoSitemap() throws InterruptedException {
        // GIVEN a finder that finds nothing
        SitemapFinderResult nothing = new SitemapFinderResult(List.of(), Map.of());
        DefaultSiteDiscoveryService service = service(
                domain -> SiteCheckOutcome.success(ROOT, HOMEPAGE),
                recordingRobotsStep(robotsSuccess),
                recordingFinder(nothing));

        // WHEN the site is discovered
        SiteObservation observation = service.discover(SITE);

        // THEN it fails with no_sitemap and carries both observed steps
        assertThat(observation.result()).isEqualTo(DiscoveryResult.failed(ROOT, ROBOTS_URL, "no_sitemap"));
        assertThat(observation.failedStep()).contains(FailedStep.SITEMAP);
        assertThat(observation.robots()).contains(robotsSuccess);
        assertThat(observation.sitemaps()).contains(nothing);
    }

    @Test
    void foundSitemapGivesSuccess() throws InterruptedException {
        // GIVEN a finder that finds a sitemap
        SitemapFinderResult found = new SitemapFinderResult(List.of(SITEMAP), Map.of());
        DefaultSiteDiscoveryService service = service(
                domain -> SiteCheckOutcome.success(ROOT, HOMEPAGE),
                recordingRobotsStep(robotsSuccess),
                recordingFinder(found));

        // WHEN the site is discovered
        SiteObservation observation = service.discover(SITE);

        // THEN it succeeds and the homepage of the site check reached the finder
        assertThat(observation.result()).isEqualTo(DiscoveryResult.success(ROOT, ROBOTS_URL));
        assertThat(observation.failedStep()).isEmpty();
        assertThat(observation.sitemaps()).contains(found);
        assertThat(homepagePassedToFinder.get()).contains(HOMEPAGE);
    }

    private DefaultSiteDiscoveryService service(
            SiteCheckService siteCheck, RobotsStepService robotsStep, SitemapFinderService finder) {
        return new DefaultSiteDiscoveryService(siteCheck, new StoredRobotsStub(), robotsStep, finder);
    }

    private RobotsStepService recordingRobotsStep(RobotsStepOutcome outcome) {
        return (canonicalRoot, stored) -> {
            storedPassedToStep.set(stored);
            return outcome;
        };
    }

    private SitemapFinderService recordingFinder(SitemapFinderResult result) {
        return (canonicalRoot, rules, homepage) -> {
            homepagePassedToFinder.set(homepage);
            return result;
        };
    }

    private static RobotsStepService failingRobotsStep() {
        return (canonicalRoot, stored) -> {
            throw new AssertionError("robots step must not run");
        };
    }

    private static SitemapFinderService failingFinder() {
        return (String canonicalRoot, RobotsRules rules, Optional<Homepage> homepage) -> {
            throw new AssertionError("sitemap finder must not run");
        };
    }

    private static final class StoredRobotsStub implements RobotsStorageService {

        @Override
        public StoredRobots save(long indexPlanId, RobotsFetchResult result) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean confirmNotModified(long indexPlanId, String etag, String lastModified) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StoredRobots> fetch(long indexPlanId) {
            return indexPlanId == STORED.indexPlanId() ? Optional.of(STORED) : Optional.empty();
        }

        @Override
        public boolean needsRefresh(long indexPlanId) {
            throw new UnsupportedOperationException();
        }

        @Override
        public boolean isStale(StoredRobots stored) {
            throw new UnsupportedOperationException();
        }
    }
}
