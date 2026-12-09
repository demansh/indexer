package com.dem.indexer.discovery.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

@ConfigurationProperties("indexer.clearance")
public record ClearanceProperties(
        Resource inputFile,
        @DefaultValue("5000") int loadBatchSize,
        @DefaultValue("5s") Duration connectTimeout,
        @DefaultValue("10s") Duration headersTimeout,
        @DefaultValue("10s") Duration bodyReadTimeout,
        String userAgent,
        @DefaultValue("false") boolean enabled,
        @DefaultValue("1000") int fetchBatchSize,
        @DefaultValue("200") int concurrency,
        @DefaultValue("1000") int progressLogEvery,
        @DefaultValue("20s") Duration shutdownGracePeriod,
        @DefaultValue("10") int maxConsecutiveDbErrors) {

    public ClearanceProperties {
        requirePositive("indexer.clearance.load-batch-size", loadBatchSize);
        requirePositive("indexer.clearance.connect-timeout", connectTimeout);
        requirePositive("indexer.clearance.headers-timeout", headersTimeout);
        requirePositive("indexer.clearance.body-read-timeout", bodyReadTimeout);
        requirePositive("indexer.clearance.fetch-batch-size", fetchBatchSize);
        requirePositive("indexer.clearance.concurrency", concurrency);
        requirePositive("indexer.clearance.progress-log-every", progressLogEvery);
        requirePositive("indexer.clearance.shutdown-grace-period", shutdownGracePeriod);
        requirePositive("indexer.clearance.max-consecutive-db-errors", maxConsecutiveDbErrors);
    }

    private static void requirePositive(String propertyName, int value) {
        if (value <= 0) {
            throw new IllegalArgumentException(propertyName + " must be positive: " + value);
        }
    }

    private static void requirePositive(String propertyName, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(propertyName + " must be positive: " + value);
        }
    }
}
