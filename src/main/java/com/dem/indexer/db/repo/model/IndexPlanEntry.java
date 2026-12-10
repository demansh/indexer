package com.dem.indexer.db.repo.model;

import java.time.OffsetDateTime;

public record IndexPlanEntry(
        long id,
        String domain,
        String canonicalUrl,
        String robotsTxtUrl,
        String discoveryStatus,
        String discoveryError,
        OffsetDateTime lastDiscoveryAt,
        OffsetDateTime nextDiscoveryAt,
        int discoveryFailures,
        OffsetDateTime createdAt) {}
