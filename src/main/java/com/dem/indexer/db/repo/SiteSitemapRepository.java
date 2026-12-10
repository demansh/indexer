package com.dem.indexer.db.repo;

import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.StoredSitemap;
import java.util.Collection;
import java.util.List;

public interface SiteSitemapRepository {

    int upsert(long indexPlanId, Collection<FoundSitemap> sitemaps);

    int deleteAllExcept(long indexPlanId, Collection<String> keptUrls);

    List<StoredSitemap> fetchBySite(long indexPlanId);
}
