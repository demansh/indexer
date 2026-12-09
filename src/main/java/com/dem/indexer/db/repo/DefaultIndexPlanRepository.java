package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.INDEX_PLAN;

import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.db.repo.model.PendingSite;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import org.jooq.DSLContext;
import org.jooq.Records;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

@Repository
public class DefaultIndexPlanRepository implements IndexPlanRepository {

    private final DSLContext dsl;

    public DefaultIndexPlanRepository(DSLContext dsl) {
        this.dsl = dsl;
    }

    @Override
    public int insertDomains(Collection<String> domains) {
        if (domains.isEmpty()) {
            return 0;
        }
        return dsl.insertInto(INDEX_PLAN, INDEX_PLAN.DOMAIN)
                .valuesOfRows(domains.stream().map(DSL::row).toList())
                .onConflictDoNothing()
                .execute();
    }

    @Override
    public List<PendingSite> fetchPending(long afterId, int limit) {
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        return dsl.select(INDEX_PLAN.ID, INDEX_PLAN.DOMAIN)
                .from(INDEX_PLAN)
                .where(INDEX_PLAN.CLEARANCE_STATUS.isNull())
                .and(INDEX_PLAN.ID.gt(afterId))
                .orderBy(INDEX_PLAN.ID)
                .limit(limit)
                .fetch(row -> new PendingSite(row.value1(), row.value2()));
    }

    @Override
    public void saveClearance(long id, ClearanceResult result, OffsetDateTime clearedAt) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(clearedAt, "clearedAt");
        int updatedRows = dsl.update(INDEX_PLAN)
                .set(INDEX_PLAN.CANONICAL_URL, result.canonicalUrl())
                .set(INDEX_PLAN.ROBOTS_TXT_URL, result.robotsTxtUrl())
                .set(INDEX_PLAN.CLEARANCE_STATUS, result.status().dbValue())
                .set(INDEX_PLAN.CLEARANCE_ERROR, result.error())
                .set(INDEX_PLAN.LAST_CLEARANCE_AT, clearedAt)
                .where(INDEX_PLAN.ID.eq(id))
                .execute();
        if (updatedRows != 1) {
            throw new IllegalStateException(
                    "Expected to update one index_plan row with id " + id + " but updated " + updatedRows);
        }
    }

    @Override
    public List<IndexPlanEntry> fetchPage(long offset, int limit) {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        return dsl.select(
                        INDEX_PLAN.ID,
                        INDEX_PLAN.DOMAIN,
                        INDEX_PLAN.CANONICAL_URL,
                        INDEX_PLAN.ROBOTS_TXT_URL,
                        INDEX_PLAN.CLEARANCE_STATUS,
                        INDEX_PLAN.CLEARANCE_ERROR,
                        INDEX_PLAN.LAST_CLEARANCE_AT,
                        INDEX_PLAN.CREATED_AT)
                .from(INDEX_PLAN)
                .orderBy(INDEX_PLAN.ID)
                .limit(limit)
                .offset(offset)
                .fetch(Records.mapping(IndexPlanEntry::new));
    }

    @Override
    public long countAll() {
        return dsl.selectCount().from(INDEX_PLAN).fetchSingle().value1();
    }
}
