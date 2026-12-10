package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.SITE_ROBOTS;

import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.db.tables.records.SiteRobotsRecord;
import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.Optional;
import org.jooq.DSLContext;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

@Repository
public class DefaultSiteRobotsRepository implements SiteRobotsRepository {

    private final DSLContext dsl;

    public DefaultSiteRobotsRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public int upsert(StoredRobots robots) {
        Objects.requireNonNull(robots, "robots");
        return dsl.insertInto(SITE_ROBOTS)
                .set(SITE_ROBOTS.INDEX_PLAN_ID, robots.indexPlanId())
                .set(SITE_ROBOTS.URL, robots.url())
                .set(SITE_ROBOTS.HTTP_STATUS, robots.httpStatus())
                .set(SITE_ROBOTS.FETCH_ERROR, robots.fetchError())
                .set(SITE_ROBOTS.BODY, robots.body())
                .set(SITE_ROBOTS.BODY_TRUNCATED, robots.bodyTruncated())
                .set(SITE_ROBOTS.CONTENT_HASH, robots.contentHash())
                .set(SITE_ROBOTS.ETAG, robots.etag())
                .set(SITE_ROBOTS.LAST_MODIFIED, robots.lastModified())
                .set(SITE_ROBOTS.FETCHED_AT, robots.fetchedAt())
                .set(SITE_ROBOTS.CHANGED_AT, robots.changedAt())
                .onConflict(SITE_ROBOTS.INDEX_PLAN_ID)
                .doUpdate()
                .set(SITE_ROBOTS.URL, DSL.excluded(SITE_ROBOTS.URL))
                .set(SITE_ROBOTS.HTTP_STATUS, DSL.excluded(SITE_ROBOTS.HTTP_STATUS))
                .set(SITE_ROBOTS.FETCH_ERROR, DSL.excluded(SITE_ROBOTS.FETCH_ERROR))
                .set(SITE_ROBOTS.BODY, DSL.excluded(SITE_ROBOTS.BODY))
                .set(SITE_ROBOTS.BODY_TRUNCATED, DSL.excluded(SITE_ROBOTS.BODY_TRUNCATED))
                .set(SITE_ROBOTS.CONTENT_HASH, DSL.excluded(SITE_ROBOTS.CONTENT_HASH))
                .set(SITE_ROBOTS.ETAG, DSL.excluded(SITE_ROBOTS.ETAG))
                .set(SITE_ROBOTS.LAST_MODIFIED, DSL.excluded(SITE_ROBOTS.LAST_MODIFIED))
                .set(SITE_ROBOTS.FETCHED_AT, DSL.excluded(SITE_ROBOTS.FETCHED_AT))
                .set(SITE_ROBOTS.CHANGED_AT, DSL.excluded(SITE_ROBOTS.CHANGED_AT))
                .execute();
    }

    @Override
    public int updateValidators(long indexPlanId, String etag, String lastModified, OffsetDateTime fetchedAt) {
        Objects.requireNonNull(fetchedAt, "fetchedAt");
        return dsl.update(SITE_ROBOTS)
                .set(SITE_ROBOTS.ETAG, DSL.coalesce(DSL.val(etag, SITE_ROBOTS.ETAG), SITE_ROBOTS.ETAG))
                .set(
                        SITE_ROBOTS.LAST_MODIFIED,
                        DSL.coalesce(DSL.val(lastModified, SITE_ROBOTS.LAST_MODIFIED), SITE_ROBOTS.LAST_MODIFIED))
                .set(SITE_ROBOTS.FETCHED_AT, fetchedAt)
                .where(SITE_ROBOTS.INDEX_PLAN_ID.eq(indexPlanId))
                .execute();
    }

    @Override
    public Optional<StoredRobots> fetchBySite(long indexPlanId) {
        return dsl.selectFrom(SITE_ROBOTS)
                .where(SITE_ROBOTS.INDEX_PLAN_ID.eq(indexPlanId))
                .fetchOptional(DefaultSiteRobotsRepository::toStoredRobots);
    }

    private static StoredRobots toStoredRobots(SiteRobotsRecord record) {
        return new StoredRobots(
                record.getIndexPlanId(),
                record.getUrl(),
                record.getHttpStatus(),
                record.getFetchError(),
                record.getBody(),
                record.getBodyTruncated(),
                record.getContentHash(),
                record.getEtag(),
                record.getLastModified(),
                record.getFetchedAt(),
                record.getChangedAt());
    }
}
