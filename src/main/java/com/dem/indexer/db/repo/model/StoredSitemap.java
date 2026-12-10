package com.dem.indexer.db.repo.model;

import java.time.OffsetDateTime;
import java.util.Objects;

public record StoredSitemap(long id, String url, SitemapSource source, SitemapKind kind, OffsetDateTime createdAt) {

    public StoredSitemap {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(source, "source");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(createdAt, "createdAt");
    }
}
