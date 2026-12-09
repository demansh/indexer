package com.dem.indexer.db.repo.model;

public enum ClearanceStatus {
    SUCCESS("success"),
    FAILED("failed");

    private final String dbValue;

    ClearanceStatus(String dbValue) {
        this.dbValue = dbValue;
    }

    public String dbValue() {
        return dbValue;
    }
}
