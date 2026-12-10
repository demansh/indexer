package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.StoredRobots;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DefaultSiteRobotsRepositoryTest {

    private static final String URL = "https://www.a.com/robots.txt";
    private static final OffsetDateTime T1 = OffsetDateTime.of(2026, 12, 10, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final OffsetDateTime T2 = T1.plusHours(1);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private SiteRobotsRepository repository;

    private long siteId;
    private long otherSiteId;

    @BeforeEach
    void createSites() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        siteId = insertSite("a.com");
        otherSiteId = insertSite("b.com");
    }

    @Test
    void fetchOfSiteWithoutRowIsEmpty() {
        // GIVEN a site without robots.txt
        // WHEN its row is fetched
        // THEN nothing is returned
        assertThat(repository.fetchBySite(siteId)).isEmpty();
    }

    @Test
    void upsertInsertsRowAndFetchReturnsAllColumns() {
        // GIVEN a site without robots.txt
        StoredRobots robots = success(siteId, "User-agent: *", "hash1", T1, T1);

        // WHEN the row is upserted
        int affectedRows = repository.upsert(robots);

        // THEN it is stored with all values
        assertThat(affectedRows).isEqualTo(1);
        assertThat(repository.fetchBySite(siteId)).hasValueSatisfying(stored -> assertSame(stored, robots));
    }

    @Test
    void upsertOfExistingSiteReplacesAllColumns() {
        // GIVEN a site with stored robots.txt
        repository.upsert(success(siteId, "User-agent: *", "hash1", T1, T1));

        // WHEN a fetch error is upserted for the same site
        StoredRobots error = new StoredRobots(siteId, URL, null, "timeout", null, false, null, null, null, T2, T2);
        int affectedRows = repository.upsert(error);

        // THEN the row is replaced
        assertThat(affectedRows).isEqualTo(1);
        assertThat(repository.fetchBySite(siteId)).hasValueSatisfying(stored -> assertSame(stored, error));
    }

    @Test
    void updateValidatorsChangesOnlyFetchedAtAndValidatorsOfOneSite() {
        // GIVEN two sites with stored robots.txt
        StoredRobots robots = success(siteId, "User-agent: *", "hash1", T1, T1);
        StoredRobots other = success(otherSiteId, "User-agent: *", "hash1", T1, T1);
        repository.upsert(robots);
        repository.upsert(other);

        // WHEN the validators of the first site are updated
        int affectedRows = repository.updateValidators(siteId, "\"v2\"", "lm2", T2);

        // THEN only fetched_at and the validators of that site change
        assertThat(affectedRows).isEqualTo(1);
        assertThat(repository.fetchBySite(siteId))
                .hasValueSatisfying(stored -> assertSame(
                        stored,
                        new StoredRobots(
                                siteId, URL, 200, null, "User-agent: *", false, "hash1", "\"v2\"", "lm2", T2, T1)));
        assertThat(repository.fetchBySite(otherSiteId)).hasValueSatisfying(stored -> assertSame(stored, other));
    }

    @Test
    void updateValidatorsKeepsValidatorsMissingFromResponse() {
        // GIVEN a site with stored validators
        repository.upsert(success(siteId, "User-agent: *", "hash1", T1, T1));

        // WHEN the update returns no validators
        repository.updateValidators(siteId, null, null, T2);

        // THEN the stored validators are kept
        assertThat(repository.fetchBySite(siteId)).hasValueSatisfying(stored -> {
            assertThat(stored.etag()).isEqualTo("\"v1\"");
            assertThat(stored.lastModified()).isEqualTo("lm1");
        });
    }

    @Test
    void updateValidatorsOfSiteWithoutRowChangesNothing() {
        // GIVEN a site without robots.txt
        // WHEN its validators are updated
        // THEN no row is affected
        assertThat(repository.updateValidators(siteId, "\"v2\"", "lm2", T2)).isZero();
        assertThat(repository.fetchBySite(siteId)).isEmpty();
    }

    private static StoredRobots success(
            long indexPlanId, String body, String hash, OffsetDateTime fetchedAt, OffsetDateTime changedAt) {
        return new StoredRobots(indexPlanId, URL, 200, null, body, false, hash, "\"v1\"", "lm1", fetchedAt, changedAt);
    }

    private static void assertSame(StoredRobots actual, StoredRobots expected) {
        assertThat(actual)
                .usingRecursiveComparison()
                .ignoringFields("fetchedAt", "changedAt")
                .isEqualTo(expected);
        assertThat(actual.fetchedAt()).isAtSameInstantAs(expected.fetchedAt());
        assertThat(actual.changedAt()).isAtSameInstantAs(expected.changedAt());
    }

    private long insertSite(String domain) {
        return dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, domain)
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();
    }
}
