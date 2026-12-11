package com.dem.indexer.admin.model;

import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.db.repo.model.StoredSitemap;
import java.util.List;
import java.util.Objects;

public record SiteDiscoveryDetails(IndexPlanEntry site, RobotsMetadata robots, List<StoredSitemap> sitemaps) {

    public SiteDiscoveryDetails {
        Objects.requireNonNull(site, "site");
        sitemaps = List.copyOf(sitemaps);
    }
}
