package com.dem.indexer.db;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static com.dem.indexer.db.Tables.SITE_SITEMAP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.tables.records.SiteSitemapRecord;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class SiteSitemapTableTest {

    private static final String SITEMAP_URL = "https://www.example.com/sitemap.xml";

    @Autowired
    private DSLContext dsl;

    private long siteId;

    @BeforeEach
    void createSite() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        siteId = dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "example.com")
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();
    }

    @Test
    void sitemapOfExistingSiteIsInserted() {
        // GIVEN an existing site
        // WHEN a sitemap of the site is inserted
        SiteSitemapRecord inserted = insertSitemap(siteId, SITEMAP_URL, "robots", "urlset");

        // THEN it gets an id and creation time and keeps its values
        assertThat(inserted.getId()).isNotNull();
        assertThat(inserted.getCreatedAt()).isNotNull();
        assertThat(inserted.getIndexPlanId()).isEqualTo(siteId);
        assertThat(inserted.getUrl()).isEqualTo(SITEMAP_URL);
        assertThat(inserted.getSource()).isEqualTo("robots");
        assertThat(inserted.getKind()).isEqualTo("urlset");
    }

    @Test
    void sitemapOfMissingSiteIsRejected() {
        // GIVEN a site id that does not exist
        long missingSiteId = siteId + 1_000;

        // WHEN a sitemap of the missing site is inserted
        // THEN the foreign key rejects it
        assertThatThrownBy(() -> insertSitemap(missingSiteId, SITEMAP_URL, "robots", "urlset"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_sitemap_index_plan_id_fkey");
    }

    @Test
    void duplicateSitemapOfSiteIsRejected() {
        // GIVEN a site with a sitemap found in robots.txt
        insertSitemap(siteId, SITEMAP_URL, "robots", "urlset");

        // WHEN the same sitemap is inserted again from another source
        // THEN the unique constraint rejects it
        assertThatThrownBy(() -> insertSitemap(siteId, SITEMAP_URL, "guessed", "urlset"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_sitemap_index_plan_id_url_key");
    }

    @Test
    void sameSitemapUrlOfAnotherSiteIsAccepted() {
        // GIVEN a site with a sitemap and another site
        insertSitemap(siteId, SITEMAP_URL, "robots", "urlset");
        long otherSiteId = dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, "other.com")
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();

        // WHEN the same URL is inserted for the other site
        insertSitemap(otherSiteId, SITEMAP_URL, "robots", "urlset");

        // THEN both rows are stored
        assertThat(dsl.fetchCount(SITE_SITEMAP)).isEqualTo(2);
    }

    @Test
    void allowedSourcesAndKindsAreAccepted() {
        // GIVEN sitemaps with each allowed source and kind
        // WHEN they are inserted
        insertSitemap(siteId, "https://www.example.com/a.xml", "robots", "urlset");
        insertSitemap(siteId, "https://www.example.com/b.xml", "html", "sitemapindex");
        insertSitemap(siteId, "https://www.example.com/c.txt", "guessed", "text");

        // THEN all rows are stored
        assertThat(dsl.fetchCount(SITE_SITEMAP)).isEqualTo(3);
    }

    @Test
    void unknownSourceIsRejected() {
        // GIVEN a sitemap with a source outside the allowed values
        // WHEN it is inserted
        // THEN the source check constraint rejects it
        assertThatThrownBy(() -> insertSitemap(siteId, SITEMAP_URL, "feed", "urlset"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_sitemap_source_check");
    }

    @Test
    void unknownKindIsRejected() {
        // GIVEN a sitemap with a kind outside the allowed values
        // WHEN it is inserted
        // THEN the kind check constraint rejects it
        assertThatThrownBy(() -> insertSitemap(siteId, SITEMAP_URL, "robots", "rss"))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining("site_sitemap_kind_check");
    }

    @Test
    void deletingSiteDeletesItsSitemaps() {
        // GIVEN a site with two sitemaps
        insertSitemap(siteId, "https://www.example.com/a.xml", "robots", "urlset");
        insertSitemap(siteId, "https://www.example.com/b.xml", "html", "sitemapindex");

        // WHEN the site is deleted
        dsl.deleteFrom(INDEX_PLAN).where(INDEX_PLAN.ID.eq(siteId)).execute();

        // THEN its sitemaps are deleted too
        assertThat(dsl.fetchCount(SITE_SITEMAP)).isZero();
    }

    private SiteSitemapRecord insertSitemap(long indexPlanId, String url, String source, String kind) {
        return dsl.insertInto(SITE_SITEMAP)
                .set(SITE_SITEMAP.INDEX_PLAN_ID, indexPlanId)
                .set(SITE_SITEMAP.URL, url)
                .set(SITE_SITEMAP.SOURCE, source)
                .set(SITE_SITEMAP.KIND, kind)
                .returning()
                .fetchSingle();
    }
}
