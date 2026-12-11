package com.dem.indexer.admin.service.interfaces;

import com.dem.indexer.admin.model.SiteDiscoveryDetails;

/** Reads what discovery stored for one site of the index plan for the admin API. */
public interface SiteDiscoveryAdminService {

    /**
     * Returns the index plan row, the robots.txt metadata without its body and the sitemaps of the site; throws
     * {@code SiteNotFoundException} when the site does not exist.
     */
    SiteDiscoveryDetails fetch(long id);
}
