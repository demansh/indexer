package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import com.dem.indexer.discovery.model.SiteCheckOutcome;
import com.dem.indexer.discovery.model.SiteObservation;
import com.dem.indexer.discovery.model.SitemapFinderResult;
import com.dem.indexer.discovery.service.interfaces.RobotsStepService;
import com.dem.indexer.discovery.service.interfaces.RobotsStorageService;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import com.dem.indexer.discovery.service.interfaces.SiteDiscoveryService;
import com.dem.indexer.discovery.service.interfaces.SitemapFinderService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultSiteDiscoveryService implements SiteDiscoveryService {

    static final String NO_SITEMAP = "no_sitemap";

    private final SiteCheckService siteCheckService;
    private final RobotsStorageService robotsStorageService;
    private final RobotsStepService robotsStepService;
    private final SitemapFinderService sitemapFinderService;

    public DefaultSiteDiscoveryService(
            SiteCheckService siteCheckService,
            RobotsStorageService robotsStorageService,
            RobotsStepService robotsStepService,
            SitemapFinderService sitemapFinderService) {
        this.siteCheckService = siteCheckService;
        this.robotsStorageService = robotsStorageService;
        this.robotsStepService = robotsStepService;
        this.sitemapFinderService = sitemapFinderService;
    }

    @Override
    public SiteObservation discover(DueSite site) throws InterruptedException {
        SiteCheckOutcome siteCheck = siteCheckService.check(site.domain());
        if (!siteCheck.isSuccess()) {
            return SiteObservation.siteCheckFailed(DiscoveryResult.failed(null, null, siteCheck.failureReason()));
        }
        String canonicalUrl = siteCheck.canonicalUrl();
        RobotsStepOutcome robots = robotsStepService.run(canonicalUrl, robotsStorageService.fetch(site.id()));
        if (!robots.isSuccess()) {
            return SiteObservation.robotsFailed(
                    DiscoveryResult.failed(canonicalUrl, null, robots.failureReason()), robots);
        }
        String robotsTxtUrl = robots.observed().url();
        SitemapFinderResult sitemaps = sitemapFinderService.find(canonicalUrl, robots.rules(), siteCheck.homepage());
        if (sitemaps.sitemaps().isEmpty()) {
            return SiteObservation.noSitemap(
                    DiscoveryResult.failed(canonicalUrl, robotsTxtUrl, NO_SITEMAP), robots, sitemaps);
        }
        return SiteObservation.success(DiscoveryResult.success(canonicalUrl, robotsTxtUrl), robots, sitemaps);
    }
}
