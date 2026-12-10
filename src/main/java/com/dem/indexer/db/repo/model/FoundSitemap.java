package com.dem.indexer.db.repo.model;

import java.util.Objects;

public record FoundSitemap(String url, SitemapSource source, SitemapKind kind) {

    public FoundSitemap {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(kind, "kind");
    }
}
