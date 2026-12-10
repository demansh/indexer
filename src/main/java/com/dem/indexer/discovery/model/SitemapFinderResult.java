package com.dem.indexer.discovery.model;

import com.dem.indexer.db.repo.model.FoundSitemap;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

public record SitemapFinderResult(List<FoundSitemap> sitemaps, Map<SitemapRejection, Integer> rejections) {

    public SitemapFinderResult {
        sitemaps = List.copyOf(Objects.requireNonNull(sitemaps, "sitemaps"));
        EnumMap<SitemapRejection, Integer> counts = new EnumMap<>(SitemapRejection.class);
        counts.putAll(Objects.requireNonNull(rejections, "rejections"));
        rejections = Map.copyOf(counts);
    }

    public int rejected(SitemapRejection rejection) {
        return rejections.getOrDefault(rejection, 0);
    }
}
