package com.dem.indexer.db.repo.model;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class StoredRobotsTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 10, 12, 0, 0, 0, ZoneOffset.UTC);

    static Stream<Arguments> accessByOutcome() {
        return Stream.of(
                Arguments.of(200, null, RobotsAccess.RULES),
                Arguments.of(204, null, RobotsAccess.RULES),
                Arguments.of(301, null, RobotsAccess.ALLOW_ALL),
                Arguments.of(404, null, RobotsAccess.ALLOW_ALL),
                Arguments.of(410, null, RobotsAccess.ALLOW_ALL),
                Arguments.of(500, null, RobotsAccess.DISALLOW_ALL),
                Arguments.of(503, null, RobotsAccess.DISALLOW_ALL),
                Arguments.of(null, "connect timed out", RobotsAccess.DISALLOW_ALL));
    }

    @ParameterizedTest
    @MethodSource("accessByOutcome")
    void effectiveAccessFollowsStatus(Integer httpStatus, String fetchError, RobotsAccess expected) {
        // GIVEN robots.txt stored with the given outcome
        StoredRobots robots = new StoredRobots(
                1L, "https://www.a.com/robots.txt", httpStatus, fetchError, null, false, null, null, null, NOW, NOW);

        // WHEN its effective access is derived
        RobotsAccess access = robots.access();

        // THEN it matches the status class
        assertThat(access).isEqualTo(expected);
    }
}
