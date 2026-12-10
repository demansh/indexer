package com.dem.indexer.discovery.model;

import java.time.Duration;

public record DiscoveryPassSummary(
        long succeeded, long failed, long retired, long leftPending, boolean completed, Duration elapsed) {

    public long processed() {
        return succeeded + failed + leftPending;
    }
}
