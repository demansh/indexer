package com.dem.indexer.db.repo.model;

import java.util.Objects;

public record ClearanceResult(String canonicalUrl, String robotsTxtUrl, ClearanceStatus status, String error) {

    public ClearanceResult {
        Objects.requireNonNull(status, "status");
    }

    public static ClearanceResult success(String canonicalUrl, String robotsTxtUrl) {
        return new ClearanceResult(
                Objects.requireNonNull(canonicalUrl, "canonicalUrl"),
                Objects.requireNonNull(robotsTxtUrl, "robotsTxtUrl"),
                ClearanceStatus.SUCCESS,
                null);
    }

    public static ClearanceResult failed(String canonicalUrl, String robotsTxtUrl, String error) {
        return new ClearanceResult(
                canonicalUrl, robotsTxtUrl, ClearanceStatus.FAILED, Objects.requireNonNull(error, "error"));
    }
}
