package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.SiteSitemapRepository;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.StoredSitemap;
import com.dem.indexer.discovery.service.interfaces.SitemapStorageService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnDiscoveryRole
public class DefaultSitemapStorageService implements SitemapStorageService {

    private final SiteSitemapRepository repository;

    public DefaultSitemapStorageService(SiteSitemapRepository repository) {
        this.repository = repository;
    }

    @Override
    @Transactional
    public void merge(long indexPlanId, List<FoundSitemap> sitemaps) {
        Collection<FoundSitemap> uniqueSitemaps = collapseDuplicateUrls(sitemaps);
        repository.upsert(indexPlanId, uniqueSitemaps);
        repository.deleteAllExcept(
                indexPlanId, uniqueSitemaps.stream().map(FoundSitemap::url).toList());
    }

    @Override
    @Transactional(readOnly = true)
    public List<StoredSitemap> fetch(long indexPlanId) {
        return repository.fetchBySite(indexPlanId);
    }

    private static Collection<FoundSitemap> collapseDuplicateUrls(List<FoundSitemap> sitemaps) {
        Objects.requireNonNull(sitemaps, "sitemaps");
        Map<String, FoundSitemap> sitemapsByUrl = new LinkedHashMap<>();
        for (FoundSitemap sitemap : sitemaps) {
            Objects.requireNonNull(sitemap, "sitemap");
            sitemapsByUrl.merge(sitemap.url(), sitemap, DefaultSitemapStorageService::higherPriority);
        }
        return sitemapsByUrl.values();
    }

    private static FoundSitemap higherPriority(FoundSitemap kept, FoundSitemap candidate) {
        return candidate.source().compareTo(kept.source()) < 0 ? candidate : kept;
    }
}
