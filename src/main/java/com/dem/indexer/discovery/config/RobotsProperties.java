package com.dem.indexer.discovery.config;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

@ConfigurationProperties("indexer.robots")
public record RobotsProperties(@DefaultValue("24h") Duration maxAge) {

    public RobotsProperties {
        if (maxAge == null || maxAge.isNegative() || maxAge.isZero()) {
            throw new IllegalArgumentException("indexer.robots.max-age must be positive: " + maxAge);
        }
    }
}
