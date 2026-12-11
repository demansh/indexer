package com.dem.indexer.discovery.model;

import java.time.Duration;
import java.util.EnumMap;
import java.util.Map;
import java.util.Objects;

public record DiscoveryPassSummary(
        long succeeded,
        long failed,
        long retired,
        long leftPending,
        boolean completed,
        Duration elapsed,
        Map<FailedStep, Long> failuresByStep,
        Map<SitemapRejection, Long> sitemapRejections) {

    public DiscoveryPassSummary {
        failuresByStep = copy(failuresByStep, FailedStep.class);
        sitemapRejections = copy(sitemapRejections, SitemapRejection.class);
    }

    public long processed() {
        return succeeded + failed + leftPending;
    }

    public long failedAt(FailedStep step) {
        return failuresByStep.getOrDefault(step, 0L);
    }

    public long rejected(SitemapRejection rejection) {
        return sitemapRejections.getOrDefault(rejection, 0L);
    }

    private static <K extends Enum<K>> Map<K, Long> copy(Map<K, Long> counts, Class<K> type) {
        EnumMap<K, Long> copy = new EnumMap<>(type);
        copy.putAll(Objects.requireNonNull(counts, type.getSimpleName()));
        return Map.copyOf(copy);
    }
}
