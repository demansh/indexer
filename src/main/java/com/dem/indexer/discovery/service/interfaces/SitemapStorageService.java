package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.StoredSitemap;
import java.util.List;

/**
 * Stores the sitemaps that discovery found for a site of the index plan.
 */
public interface SitemapStorageService {

    /**
     * Makes the stored sitemaps of the site match the found ones in one transaction, joining an outer one if present.
     * A sitemap found again keeps its row and gets the new source and kind, new sitemaps are inserted and sitemaps
     * that were not found again are deleted. A URL found several times is stored once with the source of the highest
     * priority: {@code robots}, {@code html}, {@code guessed}.
     */
    void merge(long indexPlanId, List<FoundSitemap> sitemaps);

    /**
     * Returns the stored sitemaps of the site in insertion order.
     */
    List<StoredSitemap> fetch(long indexPlanId);
}
