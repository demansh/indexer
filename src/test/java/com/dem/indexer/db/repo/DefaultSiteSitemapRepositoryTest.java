package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredSitemap;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;

@SpringBootTest
@Import(TestcontainersConfiguration.class)
class DefaultSiteSitemapRepositoryTest {

    private static final FoundSitemap ROBOTS_URLSET =
            new FoundSitemap("https://www.a.com/sitemap.xml", SitemapSource.ROBOTS, SitemapKind.URLSET);
    private static final FoundSitemap HTML_INDEX =
            new FoundSitemap("https://www.a.com/sitemap_index.xml", SitemapSource.HTML, SitemapKind.SITEMAPINDEX);
    private static final FoundSitemap GUESSED_TEXT =
            new FoundSitemap("https://www.a.com/sitemap.txt", SitemapSource.GUESSED, SitemapKind.TEXT);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private SiteSitemapRepository repository;

    private long siteId;
    private long otherSiteId;

    @BeforeEach
    void createSites() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        siteId = insertSite("a.com");
        otherSiteId = insertSite("b.com");
    }

    @Test
    void upsertInsertsNewSitemapsAndFetchReturnsThemInIdOrder() {
        // GIVEN a site without sitemaps
        // WHEN three sitemaps are upserted
        int affectedRows = repository.upsert(siteId, List.of(ROBOTS_URLSET, HTML_INDEX, GUESSED_TEXT));

        // THEN all of them are stored with their values in insertion order
        List<StoredSitemap> stored = repository.fetchBySite(siteId);
        assertThat(affectedRows).isEqualTo(3);
        assertThat(stored)
                .extracting(StoredSitemap::url, StoredSitemap::source, StoredSitemap::kind)
                .containsExactly(
                        tuple(ROBOTS_URLSET.url(), SitemapSource.ROBOTS, SitemapKind.URLSET),
                        tuple(HTML_INDEX.url(), SitemapSource.HTML, SitemapKind.SITEMAPINDEX),
                        tuple(GUESSED_TEXT.url(), SitemapSource.GUESSED, SitemapKind.TEXT));
        assertThat(stored).extracting(StoredSitemap::id).isSorted();
        assertThat(stored).allSatisfy(sitemap -> assertThat(sitemap.createdAt()).isNotNull());
    }

    @Test
    void upsertOfExistingUrlUpdatesSourceAndKindOnly() {
        // GIVEN a stored sitemap
        repository.upsert(siteId, List.of(ROBOTS_URLSET));
        StoredSitemap before = repository.fetchBySite(siteId).getFirst();

        // WHEN the same URL is upserted with another source and kind
        int affectedRows = repository.upsert(
                siteId, List.of(new FoundSitemap(ROBOTS_URLSET.url(), SitemapSource.GUESSED, SitemapKind.TEXT)));

        // THEN the row keeps its id and creation time and gets the new source and kind
        assertThat(affectedRows).isEqualTo(1);
        assertThat(repository.fetchBySite(siteId))
                .containsExactly(new StoredSitemap(
                        before.id(), before.url(), SitemapSource.GUESSED, SitemapKind.TEXT, before.createdAt()));
    }

    @Test
    void upsertOfUnchangedSitemapsAffectsNoRow() {
        // GIVEN stored sitemaps
        repository.upsert(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));

        // WHEN the same sitemaps are upserted again
        int affectedRows = repository.upsert(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));

        // THEN no row is updated
        assertThat(affectedRows).isZero();
    }

    @Test
    void upsertOfEmptyListDoesNothing() {
        // GIVEN a site without sitemaps
        // WHEN an empty list is upserted
        int affectedRows = repository.upsert(siteId, List.of());

        // THEN nothing is stored
        assertThat(affectedRows).isZero();
        assertThat(repository.fetchBySite(siteId)).isEmpty();
    }

    @Test
    void deleteAllExceptKeepsListedUrlsOfSiteOnly() {
        // GIVEN two sites with sitemaps
        repository.upsert(siteId, List.of(ROBOTS_URLSET, HTML_INDEX, GUESSED_TEXT));
        repository.upsert(otherSiteId, List.of(ROBOTS_URLSET, HTML_INDEX));

        // WHEN the sitemaps of the first site except one are deleted
        int deletedRows = repository.deleteAllExcept(siteId, List.of(HTML_INDEX.url()));

        // THEN the first site keeps only that sitemap and the other site keeps all of its sitemaps
        assertThat(deletedRows).isEqualTo(2);
        assertThat(repository.fetchBySite(siteId))
                .extracting(StoredSitemap::url)
                .containsExactly(HTML_INDEX.url());
        assertThat(repository.fetchBySite(otherSiteId)).hasSize(2);
    }

    @Test
    void deleteAllExceptWithEmptyListDeletesAllSitemapsOfSite() {
        // GIVEN two sites with sitemaps
        repository.upsert(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));
        repository.upsert(otherSiteId, List.of(ROBOTS_URLSET));

        // WHEN the sitemaps of the first site are deleted except none
        int deletedRows = repository.deleteAllExcept(siteId, List.of());

        // THEN the first site has no sitemaps and the other site keeps its sitemap
        assertThat(deletedRows).isEqualTo(2);
        assertThat(repository.fetchBySite(siteId)).isEmpty();
        assertThat(repository.fetchBySite(otherSiteId)).hasSize(1);
    }

    private long insertSite(String domain) {
        return dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, domain)
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();
    }
}
