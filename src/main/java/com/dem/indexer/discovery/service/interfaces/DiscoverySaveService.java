package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.discovery.model.SiteObservation;
import java.time.OffsetDateTime;

/**
 * Saves what discovery observed for one site in one transaction.
 */
public interface DiscoverySaveService {

    /**
     * Saves the site result and its next time, the robots.txt state when the robots.txt step ran (a new result or a
     * {@code 304} confirmation) and the sitemaps when the sitemap step ran. Data of steps that did not run is kept.
     */
    void save(DueSite site, SiteObservation observation, OffsetDateTime discoveredAt, DiscoverySchedule schedule);
}
