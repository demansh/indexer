package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.discovery.model.SiteObservation;

/**
 * Runs the HTTP steps of discovery for one site: site check, robots.txt and sitemaps. Nothing is saved.
 */
public interface SiteDiscoveryService {

    /**
     * Runs the steps in order; the first failing step ends the site with its reason. A site without a sitemap fails
     * with {@code no_sitemap}. Only a short read of the stored robots.txt touches the database.
     *
     * @throws InterruptedException if the calling thread is interrupted during a request
     */
    SiteObservation discover(DueSite site) throws InterruptedException;
}
