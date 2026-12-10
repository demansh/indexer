package com.dem.indexer.db.repo.model;

import java.util.Arrays;

public enum SitemapSource {
    ROBOTS("robots"),
    HTML("html"),
    GUESSED("guessed");

    private final String dbValue;

    SitemapSource(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }

    public static SitemapSource fromDbValue(String dbValue) {
        return Arrays.stream(values())
                .filter(source -> source.dbValue.equals(dbValue))
                .findFirst()
                .orElseThrow(() -> new IllegalArgumentException("Unknown sitemap source: " + dbValue));
    }
}
