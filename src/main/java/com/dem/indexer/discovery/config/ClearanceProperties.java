package com.dem.indexer.discovery.config;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;
import org.springframework.core.io.Resource;

@ConfigurationProperties("indexer.clearance")
public record ClearanceProperties(
        Resource inputFile, @DefaultValue("5000") int loadBatchSize) {

    public ClearanceProperties {
        if (loadBatchSize <= 0) {
            throw new IllegalArgumentException("indexer.clearance.load-batch-size must be positive: " + loadBatchSize);
        }
    }
}
