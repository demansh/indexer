package com.dem.indexer.discovery.model;

public enum FailedStep {
    SITE("site"),
    ROBOTS("robots"),
    SITEMAP("no_sitemap"),
    INTERNAL("internal");

    private final String label;

    FailedStep(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
