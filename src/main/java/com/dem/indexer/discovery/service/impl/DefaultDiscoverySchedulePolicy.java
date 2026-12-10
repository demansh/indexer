package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DiscoveryStatus;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.service.interfaces.DiscoverySchedulePolicy;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.random.RandomGenerator;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultDiscoverySchedulePolicy implements DiscoverySchedulePolicy {

    private static final int MAX_BACKOFF_SHIFT = 30;

    private final DiscoveryProperties properties;
    private final RandomGenerator random;

    public DefaultDiscoverySchedulePolicy(DiscoveryProperties properties, RandomGenerator discoveryRandom) {
        this.properties = properties;
        this.random = discoveryRandom;
    }

    @Override
    public DiscoverySchedule next(DiscoveryResult result, int previousFailures, OffsetDateTime now) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(now, "now");
        if (result.status() == DiscoveryStatus.SUCCESS) {
            return new DiscoverySchedule(now.plus(withJitter(properties.recheckAfter())), 0);
        }
        int failures = Math.max(previousFailures, 0) + 1;
        if (failures >= properties.maxFailures()) {
            return DiscoverySchedule.retired(failures);
        }
        Duration retryAfter = switch (FailureKind.of(result.error())) {
            case TRANSIENT -> properties.transientRetryAfter();
            case PERMANENT -> permanentRetryAfter(failures);
        };
        return new DiscoverySchedule(now.plus(withJitter(retryAfter)), failures);
    }

    private Duration permanentRetryAfter(int failures) {
        int shift = Math.min(failures - 1, MAX_BACKOFF_SHIFT);
        Duration backoff = properties.permanentRetryAfter().multipliedBy(1L << shift);
        return backoff.compareTo(properties.maxRetryAfter()) > 0 ? properties.maxRetryAfter() : backoff;
    }

    private Duration withJitter(Duration interval) {
        double factor = 1 + (2 * random.nextDouble() - 1) * properties.jitter();
        return Duration.ofMillis(Math.round(interval.toMillis() * factor));
    }
}
