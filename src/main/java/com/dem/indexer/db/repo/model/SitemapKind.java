package com.dem.indexer.db.repo.model;

import java.util.Arrays;

public enum SitemapKind {
    URLSET("urlset"),
    SITEMAPINDEX("sitemapindex"),
    TEXT("text");

    private final String dbValue;

    SitemapKind(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static SitemapKind fromDbValue(String dbValue) {
        return Arrays.stream(values())
                .filter(kind -> kind.dbValue.equals(dbValue))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown sitemap kind: " + dbValue));
    }
}
