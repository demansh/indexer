package com.dem.indexer.db.repo.model;

public enum DiscoveryStatus {
    SUCCESS("success"),
    FAILED("failed");

    private final String dbValue;

    DiscoveryStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }
}
