package com.dem.indexer.db;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static com.dem.indexer.db.Tables.SITE_ROBOTS;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.tables.records.SiteRobotsRecord;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SiteRobotsTableTest {

    private static final String ROBOTS_URL = "https://www.example.com/robots.txt";
    private static final String BODY =
            "User-agent: *\nDisallow: /private\nSitemap: https://www.example.com/sitemap.xml\n";
    private static final String HASH = "9f86d081884c7d659a2feaa0c55ad015a3bf4f1b2b0b822cd15d6c15b0f00a08";
    private static final OffsetDateTime FETCHED_AT = OffsetDateTime.of(2026, 12, 10, 12, 0, 0, 0, ZoneOffset.UTC);

    @Autowired
    private DSLContext dsl;

    private long siteId;

    @BeforeEach
    void createSite() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        siteId = createSite("example.com");
    }

    @Test
    void successfulFetchWithBodyIsInserted() {
        // GIVEN an existing site
        // WHEN robots.txt fetched with 200 is inserted with its body and validators
        SiteRobotsRecord inserted = dsl.insertInto(SITE_ROBOTS)
                .set(SITE_ROBOTS.INDEX_PLAN_ID, siteId)
                .set(SITE_ROBOTS.URL, ROBOTS_URL)
                .set(SITE_ROBOTS.HTTP_STATUS, 200)
                .set(SITE_ROBOTS.BODY, BODY)
                .set(SITE_ROBOTS.CONTENT_HASH, HASH)
                .set(SITE_ROBOTS.ETAG, "\"abc\"")
                .set(SITE_ROBOTS.LAST_MODIFIED, "Wed, 09 Dec 2026 10:00:00 GMT")
                .set(SITE_ROBOTS.FETCHED_AT, FETCHED_AT)
                .set(SITE_ROBOTS.CHANGED_AT, FETCHED_AT)
                .returning()
                .fetchSingle();

        // THEN it keeps its values and the body is not marked as truncated
        assertThat(inserted.getIndexPlanId()).isEqualTo(siteId);
        assertThat(inserted.getUrl()).isEqualTo(ROBOTS_URL);
        assertThat(inserted.getHttpStatus()).isEqualTo(200);
        assertThat(inserted.getFetchError()).isNull();
        assertThat(inserted.getBody()).isEqualTo(BODY);
        assertThat(inserted.getBodyTruncated()).isFalse();
        assertThat(inserted.getContentHash()).isEqualTo(HASH);
        assertThat(inserted.getEtag()).isEqualTo("\"abc\"");
        assertThat(inserted.getLastModified()).isEqualTo("Wed, 09 Dec 2026 10:00:00 GMT");
        assertThat(inserted.getFetchedAt()).isAtSameInstantAs(FETCHED_AT);
        assertThat(inserted.getChangedAt()).isAtSameInstantAs(FETCHED_AT);
    }

    @Test
    void notFoundWithoutBodyIsInserted() {
        // GIVEN an existing site
        // WHEN robots.txt answered with 404 is inserted without a body
        insertRobots(siteId, 404, null, null, null);

        // THEN the row is stored
        assertThat(dsl.fetchCount(SITE_ROBOTS)).isEqualTo(1);
    }

    @Test
    void fetchErrorWithoutStatusIsInserted() {
        // GIVEN an existing site
        // WHEN robots.txt that got no response is inserted with a fetch error
        insertRobots(siteId, null, "timeout", null, null);

        // THEN the row is stored
        assertThat(dsl.fetchCount(SITE_ROBOTS)).isEqualTo(1);
    }

    @Test
    void secondRowOfSameSiteIsRejected() {
        // GIVEN a site with stored robots.txt
        insertRobots(siteId, 200, null, BODY, HASH);

        // WHEN another row of the same site is inserted
        // THEN the primary key rejects it
        assertThatThrownBy(() -> insertRobots(siteId, 404, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_pkey");
    }

    @Test
    void rowOfMissingSiteIsRejected() {
        // GIVEN a site id that does not exist
        long missingSiteId = siteId + 1_000;

        // WHEN robots.txt of the missing site is inserted
        // THEN the foreign key rejects it
        assertThatThrownBy(() -> insertRobots(missingSiteId, 404, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_index_plan_id_fkey");
    }

    @Test
    void rowWithBothStatusAndFetchErrorIsRejected() {
        // GIVEN a row with an HTTP status and a fetch error
        // WHEN it is inserted
        // THEN the outcome check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, 404, "timeout", null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_outcome_check");
    }

    @Test
    void rowWithNeitherStatusNorFetchErrorIsRejected() {
        // GIVEN a row without an HTTP status and without a fetch error
        // WHEN it is inserted
        // THEN the outcome check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, null, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_outcome_check");
    }

    @Test
    void successfulFetchWithoutBodyIsRejected() {
        // GIVEN a 200 row without a body
        // WHEN it is inserted
        // THEN the body check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, 200, null, null, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_body_check");
    }

    @Test
    void clientErrorWithBodyIsRejected() {
        // GIVEN a 404 row with a body
        // WHEN it is inserted
        // THEN the body check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, 404, null, BODY, HASH))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_body_check");
    }

    @Test
    void fetchErrorWithBodyIsRejected() {
        // GIVEN a row with a fetch error and a body
        // WHEN it is inserted
        // THEN the body check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, null, "dns", BODY, HASH))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_body_check");
    }

    @Test
    void bodyWithoutContentHashIsRejected() {
        // GIVEN a 200 row with a body and without a content hash
        // WHEN it is inserted
        // THEN the content hash check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, 200, null, BODY, null))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_content_hash_check");
    }

    @Test
    void contentHashWithoutBodyIsRejected() {
        // GIVEN a 404 row with a content hash and without a body
        // WHEN it is inserted
        // THEN the content hash check rejects it
        assertThatThrownBy(() -> insertRobots(siteId, 404, null, null, HASH))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_robots_content_hash_check");
    }

    @Test
    void deletingSiteDeletesItsRobots() {
        // GIVEN a site with stored robots.txt and another site with stored robots.txt
        insertRobots(siteId, 200, null, BODY, HASH);
        long otherSiteId = createSite("other.com");
        insertRobots(otherSiteId, 404, null, null, null);

        // WHEN the first site is deleted
        dsl.deleteFrom(INDEX_PLAN).where(INDEX_PLAN.ID.eq(siteId)).execute();

        // THEN only the robots row of the other site is left
        assertThat(dsl.fetch(SITE_ROBOTS).getValues(SITE_ROBOTS.INDEX_PLAN_ID)).containsExactly(otherSiteId);
    }

    private long createSite(String domain) {
        return dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, domain)
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();
    }

    private void insertRobots(long indexPlanId, Integer httpStatus, String fetchError, String body, String hash) {
        dsl.insertInto(SITE_ROBOTS)
                .set(SITE_ROBOTS.INDEX_PLAN_ID, indexPlanId)
                .set(SITE_ROBOTS.URL, ROBOTS_URL)
                .set(SITE_ROBOTS.HTTP_STATUS, httpStatus)
                .set(SITE_ROBOTS.FETCH_ERROR, fetchError)
                .set(SITE_ROBOTS.BODY, body)
                .set(SITE_ROBOTS.CONTENT_HASH, hash)
                .set(SITE_ROBOTS.FETCHED_AT, FETCHED_AT)
                .set(SITE_ROBOTS.CHANGED_AT, FETCHED_AT)
                .execute();
    }
}
