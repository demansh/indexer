package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.SITE_SITEMAP;

import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredSitemap;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

@Repository
public class DefaultSiteSitemapRepository implements SiteSitemapRepository {

    private final DSLContext dsl;

    public DefaultSiteSitemapRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public int upsert(long indexPlanId, Collection<FoundSitemap> sitemaps) {
        Objects.requireNonNull(sitemaps, "sitemaps");
        if (sitemaps.isEmpty()) {
            return 0;
        }
        return dsl.insertInto(
                        SITE_SITEMAP,
                        SITE_SITEMAP.INDEX_PLAN_ID,
                        SITE_SITEMAP.URL,
                        SITE_SITEMAP.SOURCE,
                        SITE_SITEMAP.KIND)
                .valuesOfRows(sitemaps.stream()
                        .map(sitemap -> DSL.row(
                                indexPlanId,
                                sitemap.url(),
                                sitemap.source().dbValue(),
                                sitemap.kind().dbValue()))
                        .toList())
                .onConflict(SITE_SITEMAP.INDEX_PLAN_ID, SITE_SITEMAP.URL)
                .doUpdate()
                .set(SITE_SITEMAP.SOURCE, DSL.excluded(SITE_SITEMAP.SOURCE))
                .set(SITE_SITEMAP.KIND, DSL.excluded(SITE_SITEMAP.KIND))
                .where(SITE_SITEMAP.SOURCE.ne(DSL.excluded(SITE_SITEMAP.SOURCE)))
                .or(SITE_SITEMAP.KIND.ne(DSL.excluded(SITE_SITEMAP.KIND)))
                .execute();
    }

    @Override
    public int deleteAllExcept(long indexPlanId, Collection<String> keptUrls) {
        Objects.requireNonNull(keptUrls, "keptUrls");
        return dsl.deleteFrom(SITE_SITEMAP)
                .where(SITE_SITEMAP.INDEX_PLAN_ID.eq(indexPlanId))
                .and(SITE_SITEMAP.URL.ne(DSL.all(keptUrls.toArray(String[]::new))))
                .execute();
    }

    @Override
    public List<StoredSitemap> fetchBySite(long indexPlanId) {
        return dsl.select(
                        SITE_SITEMAP.ID,
                        SITE_SITEMAP.URL,
                        SITE_SITEMAP.SOURCE,
                        SITE_SITEMAP.KIND,
                        SITE_SITEMAP.CREATED_AT)
                .from(SITE_SITEMAP)
                .where(SITE_SITEMAP.INDEX_PLAN_ID.eq(indexPlanId))
                .orderBy(SITE_SITEMAP.ID)
                .fetch(record -> new StoredSitemap(
                        record.value1(),
                        record.value2(),
                        SitemapSource.fromDbValue(record.value3()),
                        SitemapKind.fromDbValue(record.value4()),
                        record.value5()));
    }
}
