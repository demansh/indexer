package com.dem.indexer.db.repo.model;

import java.util.Objects;

public record DiscoveryResult(String canonicalUrl, String robotsTxtUrl, DiscoveryStatus status, String error) {

    public DiscoveryResult {
        Objects.requireNonNull(status, "status");
    }

    public static DiscoveryResult success(String canonicalUrl, String robotsTxtUrl) {
        return new DiscoveryResult(
                Objects.requireNonNull(canonicalUrl, "canonicalUrl"),
                Objects.requireNonNull(robotsTxtUrl, "robotsTxtUrl"),
                DiscoveryStatus.SUCCESS,
                null);
    }

    public static DiscoveryResult failed(String canonicalUrl, String robotsTxtUrl, String error) {
        return new DiscoveryResult(
                canonicalUrl, robotsTxtUrl, DiscoveryStatus.FAILED, Objects.requireNonNull(error, "error"));
    }
}
