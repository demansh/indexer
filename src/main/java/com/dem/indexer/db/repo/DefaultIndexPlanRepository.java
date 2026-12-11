package com.dem.indexer.db.repo;

import static com.dem.indexer.db.Tables.INDEX_PLAN;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DiscoveryStatus;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.jooq.Condition;
import org.jooq.DSLContext;
import org.jooq.Field;
import org.jooq.Record10;
import org.jooq.Records;
import org.jooq.SelectSelectStep;
import org.jooq.impl.DSL;
import org.springframework.stereotype.Repository;

@Repository
public class DefaultIndexPlanRepository implements IndexPlanRepository {

    private static final Field<OffsetDateTime> DUE_AT =
            DSL.coalesce(INDEX_PLAN.NEXT_DISCOVERY_AT, DSL.inline(DueCursor.NEVER_ATTEMPTED_DUE_AT));
    private static final Condition IS_SCHEDULED =
            INDEX_PLAN.DISCOVERY_STATUS.isNull().or(INDEX_PLAN.NEXT_DISCOVERY_AT.isNotNull());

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
    public List<DueSite> fetchDue(OffsetDateTime dueBy, DueCursor after, int limit) {
        Objects.requireNonNull(dueBy, "dueBy");
        Objects.requireNonNull(after, "after");
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        return dsl.select(INDEX_PLAN.ID, INDEX_PLAN.DOMAIN, DUE_AT, INDEX_PLAN.DISCOVERY_FAILURES)
                .from(INDEX_PLAN)
                .where(IS_SCHEDULED)
                .and(DUE_AT.le(dueBy))
                .and(DSL.row(DUE_AT, INDEX_PLAN.ID).gt(after.dueAt(), after.id()))
                .orderBy(DUE_AT, INDEX_PLAN.ID)
                .limit(limit)
                .fetch(Records.mapping(DueSite::new));
    }

    @Override
    public void saveDiscovery(
            long id, DiscoveryResult result, OffsetDateTime discoveredAt, DiscoverySchedule schedule) {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(discoveredAt, "discoveredAt");
        Objects.requireNonNull(schedule, "schedule");
        boolean isSuccess = result.status() == DiscoveryStatus.SUCCESS;
        int updatedRows = dsl.update(INDEX_PLAN)
                .set(INDEX_PLAN.CANONICAL_URL, urlToSave(INDEX_PLAN.CANONICAL_URL, result.canonicalUrl(), isSuccess))
                .set(INDEX_PLAN.ROBOTS_TXT_URL, urlToSave(INDEX_PLAN.ROBOTS_TXT_URL, result.robotsTxtUrl(), isSuccess))
                .set(INDEX_PLAN.DISCOVERY_STATUS, result.status().dbValue())
                .set(INDEX_PLAN.DISCOVERY_ERROR, result.error())
                .set(INDEX_PLAN.LAST_DISCOVERY_AT, discoveredAt)
                .set(INDEX_PLAN.NEXT_DISCOVERY_AT, schedule.nextDiscoveryAt())
                .set(INDEX_PLAN.DISCOVERY_FAILURES, schedule.failures())
                .where(INDEX_PLAN.ID.eq(id))
                .execute();
        if (updatedRows != 1) {
            throw new IllegalStateException(
                    "Expected to update one index_plan row with id " + id + " but updated " + updatedRows);
        }
    }

    @Override
    public boolean requestEarlyRecheck(long id, OffsetDateTime now) {
        Objects.requireNonNull(now, "now");
        return dsl.update(INDEX_PLAN)
                        .set(INDEX_PLAN.NEXT_DISCOVERY_AT, DSL.least(INDEX_PLAN.NEXT_DISCOVERY_AT, DSL.val(now)))
                        .where(INDEX_PLAN.ID.eq(id))
                        .and(INDEX_PLAN.NEXT_DISCOVERY_AT.isNotNull())
                        .execute()
                == 1;
    }

    @Override
    public List<IndexPlanEntry> fetchPage(long offset, int limit) {
        if (offset < 0) {
            throw new IllegalArgumentException("offset must not be negative: " + offset);
        }
        if (limit <= 0) {
            throw new IllegalArgumentException("limit must be positive: " + limit);
        }
        return selectEntries()
                .from(INDEX_PLAN)
                .orderBy(INDEX_PLAN.ID)
                .limit(limit)
                .offset(offset)
                .fetch(Records.mapping(IndexPlanEntry::new));
    }

    @Override
    public Optional<IndexPlanEntry> fetchById(long id) {
        return selectEntries()
                .from(INDEX_PLAN)
                .where(INDEX_PLAN.ID.eq(id))
                .fetchOptional(Records.mapping(IndexPlanEntry::new));
    }

    @Override
    public long countAll() {
        return dsl.selectCount().from(INDEX_PLAN).fetchSingle().value1();
    }

    private SelectSelectStep<
                    Record10<
                            Long,
                            String,
                            String,
                            String,
                            String,
                            String,
                            OffsetDateTime,
                            OffsetDateTime,
                            Integer,
                            OffsetDateTime>>
            selectEntries() {
        return dsl.select(
                INDEX_PLAN.ID,
                INDEX_PLAN.DOMAIN,
                INDEX_PLAN.CANONICAL_URL,
                INDEX_PLAN.ROBOTS_TXT_URL,
                INDEX_PLAN.DISCOVERY_STATUS,
                INDEX_PLAN.DISCOVERY_ERROR,
                INDEX_PLAN.LAST_DISCOVERY_AT,
                INDEX_PLAN.NEXT_DISCOVERY_AT,
                INDEX_PLAN.DISCOVERY_FAILURES,
                INDEX_PLAN.CREATED_AT);
    }

    private static Field<String> urlToSave(Field<String> column, String discoveredUrl, boolean isSuccess) {
        return isSuccess ? DSL.val(discoveredUrl) : DSL.coalesce(column, DSL.val(discoveredUrl, column));
    }
}
