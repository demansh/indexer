package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import com.dem.indexer.discovery.model.SiteObservation;
import com.dem.indexer.discovery.service.interfaces.DiscoverySaveService;
import com.dem.indexer.discovery.service.interfaces.RobotsStorageService;
import com.dem.indexer.discovery.service.interfaces.SitemapStorageService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.OffsetDateTime;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnDiscoveryRole
public class DefaultDiscoverySaveService implements DiscoverySaveService {

    private final IndexPlanRepository indexPlanRepository;
    private final RobotsStorageService robotsStorageService;
    private final SitemapStorageService sitemapStorageService;

    public DefaultDiscoverySaveService(
            IndexPlanRepository indexPlanRepository,
            RobotsStorageService robotsStorageService,
            SitemapStorageService sitemapStorageService) {
        this.indexPlanRepository = indexPlanRepository;
        this.robotsStorageService = robotsStorageService;
        this.sitemapStorageService = sitemapStorageService;
    }

    @Override
    @Transactional
    public void save(
            DueSite site, SiteObservation observation, OffsetDateTime discoveredAt, DiscoverySchedule schedule) {
        indexPlanRepository.saveDiscovery(site.id(), observation.result(), discoveredAt, schedule);
        observation.robots().ifPresent(robots -> saveRobots(site, robots));
        observation.sitemaps().ifPresent(sitemaps -> sitemapStorageService.merge(site.id(), sitemaps.sitemaps()));
    }

    private void saveRobots(DueSite site, RobotsStepOutcome robots) {
        if (!robots.isNotModified()) {
            robotsStorageService.save(site.id(), robots.observed());
            return;
        }
        boolean isConfirmed = robotsStorageService.confirmNotModified(
                site.id(), robots.observed().etag(), robots.observed().lastModified());
        if (!isConfirmed) {
            throw new IllegalStateException(
                    "robots.txt of " + site.domain() + " answered 304 but its stored copy is gone");
        }
    }
}
