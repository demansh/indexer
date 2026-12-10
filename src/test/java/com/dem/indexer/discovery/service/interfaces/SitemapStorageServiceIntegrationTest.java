package com.dem.indexer.discovery.service.interfaces;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static com.dem.indexer.db.Tables.SITE_SITEMAP;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredSitemap;
import java.util.List;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

@SpringBootTest(properties = {"indexer.role=discovery", "indexer.discovery.user-agent=indexer-test"})
@Import(TestcontainersConfiguration.class)
class SitemapStorageServiceIntegrationTest {

    private static final FoundSitemap ROBOTS_URLSET =
            new FoundSitemap("https://www.a.com/sitemap.xml", SitemapSource.ROBOTS, SitemapKind.URLSET);
    private static final FoundSitemap HTML_INDEX =
            new FoundSitemap("https://www.a.com/sitemap_index.xml", SitemapSource.HTML, SitemapKind.SITEMAPINDEX);
    private static final FoundSitemap GUESSED_TEXT =
            new FoundSitemap("https://www.a.com/sitemap.txt", SitemapSource.GUESSED, SitemapKind.TEXT);

    @Autowired
    private DSLContext dsl;

    @Autowired
    private SitemapStorageService service;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private long siteId;
    private long otherSiteId;

    @BeforeEach
    void createSites() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        siteId = insertSite("a.com");
        otherSiteId = insertSite("b.com");
    }

    @Test
    void mergeIntoEmptySiteCreatesRows() {
        // GIVEN a site without sitemaps
        // WHEN two sitemaps are merged
        service.merge(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));

        // THEN two rows are stored
        assertThat(service.fetch(siteId))
                .extracting(StoredSitemap::url, StoredSitemap::source, StoredSitemap::kind)
                .containsExactly(
                        tuple(ROBOTS_URLSET.url(), SitemapSource.ROBOTS, SitemapKind.URLSET),
                        tuple(HTML_INDEX.url(), SitemapSource.HTML, SitemapKind.SITEMAPINDEX));
    }

    @Test
    void mergeOfDifferentListLeavesOnlyNewList() {
        // GIVEN a site with two sitemaps
        service.merge(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));

        // WHEN a list without the stored sitemaps is merged
        service.merge(siteId, List.of(GUESSED_TEXT));

        // THEN only the new sitemap is stored
        assertThat(service.fetch(siteId)).extracting(StoredSitemap::url).containsExactly(GUESSED_TEXT.url());
    }

    @Test
    void sitemapFoundAgainKeepsRowAndGetsNewSourceAndKind() {
        // GIVEN a site with a sitemap found in robots.txt
        service.merge(siteId, List.of(ROBOTS_URLSET));
        StoredSitemap before = service.fetch(siteId).getFirst();

        // WHEN the same URL is found on the homepage with another kind together with a new sitemap
        FoundSitemap foundAgain = new FoundSitemap(ROBOTS_URLSET.url(), SitemapSource.HTML, SitemapKind.SITEMAPINDEX);
        service.merge(siteId, List.of(GUESSED_TEXT, foundAgain));

        // THEN the row keeps its id and creation time and gets the new source and kind
        List<StoredSitemap> after = service.fetch(siteId);
        assertThat(after.getFirst())
                .isEqualTo(new StoredSitemap(
                        before.id(), before.url(), SitemapSource.HTML, SitemapKind.SITEMAPINDEX, before.createdAt()));
        assertThat(after).extracting(StoredSitemap::url).containsExactly(ROBOTS_URLSET.url(), GUESSED_TEXT.url());
    }

    @Test
    void mergeOfSameListTwiceChangesNoRow() {
        // GIVEN a site with merged sitemaps
        service.merge(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));
        List<String> rowVersionsBefore = fetchRowVersions();

        // WHEN the same list is merged again
        service.merge(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));

        // THEN no row is rewritten
        assertThat(fetchRowVersions()).isEqualTo(rowVersionsBefore);
    }

    @Test
    void mergeOfEmptyListDeletesAllSitemapsOfSiteOnly() {
        // GIVEN two sites with sitemaps
        service.merge(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));
        service.merge(otherSiteId, List.of(ROBOTS_URLSET));

        // WHEN an empty list is merged into the first site
        service.merge(siteId, List.of());

        // THEN the first site has no sitemaps and the other site keeps its sitemap
        assertThat(service.fetch(siteId)).isEmpty();
        assertThat(service.fetch(otherSiteId)).extracting(StoredSitemap::url).containsExactly(ROBOTS_URLSET.url());
    }

    @Test
    void duplicateUrlIsStoredOnceWithHigherPrioritySource() {
        // GIVEN a list where one URL is found as guessed, in robots.txt and on the homepage
        String url = ROBOTS_URLSET.url();
        List<FoundSitemap> found = List.of(
                new FoundSitemap(url, SitemapSource.GUESSED, SitemapKind.TEXT),
                new FoundSitemap(url, SitemapSource.ROBOTS, SitemapKind.URLSET),
                new FoundSitemap(url, SitemapSource.HTML, SitemapKind.SITEMAPINDEX),
                HTML_INDEX);

        // WHEN the list is merged
        service.merge(siteId, found);

        // THEN the URL is stored once with the robots.txt source at its first position
        assertThat(service.fetch(siteId))
                .extracting(StoredSitemap::url, StoredSitemap::source, StoredSitemap::kind)
                .containsExactly(
                        tuple(url, SitemapSource.ROBOTS, SitemapKind.URLSET),
                        tuple(HTML_INDEX.url(), SitemapSource.HTML, SitemapKind.SITEMAPINDEX));
    }

    @Test
    void mergeInRolledBackOuterTransactionLeavesPreviousSitemaps() {
        // GIVEN a site with stored sitemaps
        service.merge(siteId, List.of(ROBOTS_URLSET, HTML_INDEX));
        List<StoredSitemap> before = service.fetch(siteId);

        // WHEN another list is merged inside an outer transaction that rolls back
        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            service.merge(siteId, List.of(GUESSED_TEXT));
            assertThat(service.fetch(siteId)).extracting(StoredSitemap::url).containsExactly(GUESSED_TEXT.url());
            status.setRollbackOnly();
        });

        // THEN the previous sitemaps are left unchanged
        assertThat(service.fetch(siteId)).isEqualTo(before);
    }

    private List<String> fetchRowVersions() {
        return dsl.select(SITE_SITEMAP.ID, DSL.field("xmin::text", String.class))
                .from(SITE_SITEMAP)
                .orderBy(SITE_SITEMAP.ID)
                .fetch(record -> record.value1() + ":" + record.value2());
    }

    private long insertSite(String domain) {
        return dsl.insertInto(INDEX_PLAN)
                .set(INDEX_PLAN.DOMAIN, domain)
                .returningResult(INDEX_PLAN.ID)
                .fetchSingle()
                .value1();
    }
}
