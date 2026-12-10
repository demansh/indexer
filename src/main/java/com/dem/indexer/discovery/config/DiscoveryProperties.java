package com.dem.indexer.discovery.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

@ConfigurationProperties("indexer.discovery")
public record DiscoveryProperties(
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
        @DefaultValue("10") int maxConsecutiveDbErrors,
        @DefaultValue("30d") Duration recheckAfter,
        @DefaultValue("1d") Duration transientRetryAfter,
        @DefaultValue("7d") Duration permanentRetryAfter,
        @DefaultValue("90d") Duration maxRetryAfter,
        @DefaultValue("6") int maxFailures,
        @DefaultValue("0.1") double jitter,
        @DefaultValue("5m") Duration idlePollInterval,
        @DefaultValue("50") int maxRobotsSitemaps) {

    public DiscoveryProperties {
        requirePositive("indexer.discovery.load-batch-size", loadBatchSize);
        requirePositive("indexer.discovery.connect-timeout", connectTimeout);
        requirePositive("indexer.discovery.headers-timeout", headersTimeout);
        requirePositive("indexer.discovery.body-read-timeout", bodyReadTimeout);
        requirePositive("indexer.discovery.fetch-batch-size", fetchBatchSize);
        requirePositive("indexer.discovery.concurrency", concurrency);
        requirePositive("indexer.discovery.progress-log-every", progressLogEvery);
        requirePositive("indexer.discovery.shutdown-grace-period", shutdownGracePeriod);
        requirePositive("indexer.discovery.max-consecutive-db-errors", maxConsecutiveDbErrors);
        requirePositive("indexer.discovery.recheck-after", recheckAfter);
        requirePositive("indexer.discovery.transient-retry-after", transientRetryAfter);
        requirePositive("indexer.discovery.permanent-retry-after", permanentRetryAfter);
        requirePositive("indexer.discovery.max-retry-after", maxRetryAfter);
        requirePositive("indexer.discovery.max-failures", maxFailures);
        requirePositive("indexer.discovery.idle-poll-interval", idlePollInterval);
        requirePositive("indexer.discovery.max-robots-sitemaps", maxRobotsSitemaps);
        if (maxRetryAfter.compareTo(permanentRetryAfter) < 0) {
            throw new IllegalArgumentException(
                    "indexer.discovery.max-retry-after must not be less than indexer.discovery.permanent-retry-after: "
                            + maxRetryAfter);
        }
        if (!(jitter >= 0 && jitter < 1)) {
            throw new IllegalArgumentException("indexer.discovery.jitter must be in [0, 1): " + jitter);
        }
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
