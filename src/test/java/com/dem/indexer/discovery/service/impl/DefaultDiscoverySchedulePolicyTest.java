package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.random.RandomGenerator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class DefaultDiscoverySchedulePolicyTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 10, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final DiscoveryResult SUCCESS =
            DiscoveryResult.success("https://a.test/", "https://a.test/robots.txt");
    private static final DiscoveryResult TRANSIENT = DiscoveryResult.failed(null, null, "http_503");
    private static final DiscoveryResult PERMANENT = DiscoveryResult.failed(null, null, "dns");

    @Test
    void successIsRecheckedAfterRecheckIntervalAndResetsFailures() {
        // GIVEN a site with three failures in a row and no jitter
        // WHEN it succeeds
        DiscoverySchedule schedule = policy(0.5, 0.1).next(SUCCESS, 3, NOW);

        // THEN it is re-checked after 30 days and the counter is reset
        assertThat(schedule).isEqualTo(new DiscoverySchedule(NOW.plusDays(30), 0));
    }

    @Test
    void transientFailureIsRetriedAfterFixedInterval() {
        // GIVEN a site with two failures in a row
        // WHEN it fails with a transient error
        DiscoverySchedule schedule = policy(0.5, 0.1).next(TRANSIENT, 2, NOW);

        // THEN it is retried after one day regardless of the counter, which grows
        assertThat(schedule).isEqualTo(new DiscoverySchedule(NOW.plusDays(1), 3));
    }

    @ParameterizedTest
    @CsvSource({"0, 1, 7", "1, 2, 14", "2, 3, 28", "3, 4, 56", "4, 5, 90"})
    void permanentFailureBacksOffExponentiallyUpToCap(int previousFailures, int failures, int retryDays) {
        // GIVEN a site with some failures in a row
        // WHEN it fails with a permanent error
        DiscoverySchedule schedule = policy(0.5, 0.1).next(PERMANENT, previousFailures, NOW);

        // THEN the delay doubles with every failure and stops at 90 days
        assertThat(schedule).isEqualTo(new DiscoverySchedule(NOW.plusDays(retryDays), failures));
    }

    @ParameterizedTest
    @CsvSource({"5, 6", "6, 7", "40, 41"})
    void siteIsRetiredWhenCounterReachesMaxFailures(int previousFailures, int failures) {
        // GIVEN a site one failure short of the limit of six, or beyond it
        // WHEN it fails again, transiently or permanently
        // THEN it gets no next time
        assertThat(policy(0.5, 0.1).next(TRANSIENT, previousFailures, NOW))
                .isEqualTo(DiscoverySchedule.retired(failures));
        assertThat(policy(0.5, 0.1).next(PERMANENT, previousFailures, NOW))
                .isEqualTo(DiscoverySchedule.retired(failures));
    }

    @Test
    void permanentBackoffDoesNotOverflowWithHugeLimit() {
        // GIVEN a policy that never retires and a site with many failures
        DiscoverySchedulePolicyFixture fixture = new DiscoverySchedulePolicyFixture(0.5, 0.1, Integer.MAX_VALUE);

        // WHEN it fails permanently
        DiscoverySchedule schedule = fixture.policy().next(PERMANENT, 1000, NOW);

        // THEN the delay stays at the cap
        assertThat(schedule.nextDiscoveryAt()).isEqualTo(NOW.plusDays(90));
    }

    @Test
    void lowestRandomValueShortensIntervalByJitter() {
        // GIVEN a random source at the bottom of its range and a jitter of 10 %
        // WHEN a success is scheduled
        DiscoverySchedule schedule = policy(0.0, 0.1).next(SUCCESS, 0, NOW);

        // THEN the delay is 30 days minus 10 %
        assertThat(schedule.nextDiscoveryAt()).isEqualTo(NOW.plusDays(27));
    }

    @Test
    void highestRandomValueLengthensIntervalByLessThanJitter() {
        // GIVEN a random source at the top of its range and a jitter of 10 %
        double highest = Math.nextDown(1.0);

        // WHEN a success is scheduled
        DiscoverySchedule schedule = policy(highest, 0.1).next(SUCCESS, 0, NOW);

        // THEN the delay approaches 30 days plus 10 % without exceeding it
        assertThat(Duration.between(NOW, schedule.nextDiscoveryAt()))
                .isGreaterThan(Duration.ofDays(33).minusSeconds(1))
                .isLessThanOrEqualTo(Duration.ofDays(33));
    }

    @Test
    void zeroJitterKeepsExactInterval() {
        // GIVEN no jitter and any random value
        // WHEN a transient failure is scheduled
        DiscoverySchedule schedule = policy(0.0, 0.0).next(TRANSIENT, 0, NOW);

        // THEN the delay is exactly one day
        assertThat(schedule.nextDiscoveryAt()).isEqualTo(NOW.plusDays(1));
    }

    private static DefaultDiscoverySchedulePolicy policy(double randomValue, double jitter) {
        return new DiscoverySchedulePolicyFixture(randomValue, jitter, 6).policy();
    }

    private record DiscoverySchedulePolicyFixture(double randomValue, double jitter, int maxFailures) {

        DefaultDiscoverySchedulePolicy policy() {
            DiscoveryProperties properties = new DiscoveryProperties(
                    null,
                    1,
                    Duration.ofSeconds(1),
                    Duration.ofSeconds(1),
                    Duration.ofSeconds(1),
                    "indexer-test",
                    false,
                    1,
                    1,
                    1,
                    Duration.ofSeconds(1),
                    1,
                    Duration.ofDays(30),
                    Duration.ofDays(1),
                    Duration.ofDays(7),
                    Duration.ofDays(90),
                    maxFailures,
                    jitter,
                    Duration.ofMinutes(5),
                    50);
            return new DefaultDiscoverySchedulePolicy(properties, new FixedRandom(randomValue));
        }
    }

    private record FixedRandom(double value) implements RandomGenerator {

        @Override
        public long nextLong() {
            throw new UnsupportedOperationException();
        }

        @Override
        public double nextDouble() {
            return value;
        }
    }
}
