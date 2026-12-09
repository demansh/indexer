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
        String userAgent) {

    public ClearanceProperties {
        if (loadBatchSize <= 0) {
            throw new IllegalArgumentException("indexer.clearance.load-batch-size must be positive: " + loadBatchSize);
        }
        requirePositive("indexer.clearance.connect-timeout", connectTimeout);
        requirePositive("indexer.clearance.headers-timeout", headersTimeout);
        requirePositive("indexer.clearance.body-read-timeout", bodyReadTimeout);
    }

    private static void requirePositive(String propertyName, Duration value) {
        if (value == null || value.isNegative() || value.isZero()) {
            throw new IllegalArgumentException(propertyName + " must be positive: " + value);
        }
    }
}
