package com.dem.indexer.db.repo.model;

import java.time.OffsetDateTime;

public record DiscoverySchedule(OffsetDateTime nextDiscoveryAt, int failures) {

    public DiscoverySchedule {
        if (failures < 0) {
            throw new IllegalArgumentException("failures must not be negative: " + failures);
        }
    }

    public static DiscoverySchedule retired(int failures) {
        return new DiscoverySchedule(null, failures);
    }

    public boolean isRetired() {
        return nextDiscoveryAt == null;
    }
}
