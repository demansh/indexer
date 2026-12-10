package com.dem.indexer.discovery.model;

public enum SitemapRejection {
    SUBDOMAIN("subdomain"),
    FOREIGN_HOST("foreign_host"),
    NOT_SITEMAP("not_sitemap"),
    DISALLOWED("disallowed");

    private final String label;

    SitemapRejection(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
