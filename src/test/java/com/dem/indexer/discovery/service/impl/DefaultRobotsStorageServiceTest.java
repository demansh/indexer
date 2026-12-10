package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.SiteRobotsRepository;
import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.config.RobotsProperties;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class DefaultRobotsStorageServiceTest {

    private static final Instant NOW = Instant.parse("2026-12-10T12:00:00Z");
    private static final Duration MAX_AGE = Duration.ofHours(24);
    private static final long SITE_ID = 1L;

    private final InMemorySiteRobotsRepository repository = new InMemorySiteRobotsRepository();
    private final DefaultRobotsStorageService service = new DefaultRobotsStorageService(
            repository, new RobotsProperties(MAX_AGE), Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void siteWithoutRobotsNeedsRefresh() {
        // GIVEN a site without stored robots.txt
        // WHEN the refresh rule is checked
        // THEN it needs a refresh
        assertThat(service.needsRefresh(SITE_ID)).isTrue();
    }

    @Test
    void robotsFetchedExactlyMaxAgeAgoIsFresh() {
        // GIVEN robots.txt fetched exactly max-age ago
        repository.upsert(fetchedAt(NOW.minus(MAX_AGE)));

        // WHEN the refresh rule is checked
        // THEN it does not need a refresh
        assertThat(service.needsRefresh(SITE_ID)).isFalse();
    }

    @Test
    void robotsFetchedJustOverMaxAgeAgoNeedsRefresh() {
        // GIVEN robots.txt fetched one microsecond more than max-age ago
        repository.upsert(fetchedAt(NOW.minus(MAX_AGE).minusNanos(1_000)));

        // WHEN the refresh rule is checked
        // THEN it needs a refresh
        assertThat(service.needsRefresh(SITE_ID)).isTrue();
    }

    @Test
    void recentlyFetchedRobotsIsNotStale() {
        // GIVEN robots.txt fetched an hour ago
        StoredRobots robots = fetchedAt(NOW.minus(Duration.ofHours(1)));

        // WHEN staleness is checked
        // THEN it is fresh
        assertThat(service.isStale(robots)).isFalse();
    }

    private static StoredRobots fetchedAt(Instant fetchedAt) {
        OffsetDateTime time = fetchedAt.atOffset(ZoneOffset.UTC);
        return new StoredRobots(
                SITE_ID, "https://www.a.com/robots.txt", 404, null, null, false, null, null, null, time, time);
    }

    private static final class InMemorySiteRobotsRepository implements SiteRobotsRepository {

        private final Map<Long, StoredRobots> rows = new HashMap<>();

        @Override
        public int upsert(StoredRobots robots) {
            rows.put(robots.indexPlanId(), robots);
            return 1;
        }

        @Override
        public int updateValidators(long indexPlanId, String etag, String lastModified, OffsetDateTime fetchedAt) {
            throw new UnsupportedOperationException();
        }

        @Override
        public Optional<StoredRobots> fetchBySite(long indexPlanId) {
            return Optional.ofNullable(rows.get(indexPlanId));
        }
    }
}
