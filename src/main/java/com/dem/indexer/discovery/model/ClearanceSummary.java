package com.dem.indexer.discovery.model;

import java.time.Duration;

public record ClearanceSummary(long succeeded, long failed, long leftPending, boolean completed, Duration elapsed) {

    public long processed() {
        return succeeded + failed + leftPending;
    }
}
