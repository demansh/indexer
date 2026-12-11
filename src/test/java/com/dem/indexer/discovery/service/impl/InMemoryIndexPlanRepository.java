package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongPredicate;

final class InMemoryIndexPlanRepository implements IndexPlanRepository {

    record Row(
            String domain,
            DiscoveryResult result,
            OffsetDateTime discoveredAt,
            OffsetDateTime nextDiscoveryAt,
            int failures) {

        boolean isScheduled() {
            return result == null || nextDiscoveryAt != null;
        }

        OffsetDateTime dueAt() {
            return nextDiscoveryAt == null ? DueCursor.NEVER_ATTEMPTED_DUE_AT : nextDiscoveryAt;
        }
    }

    private static final Comparator<DueSite> DUE_ORDER =
            Comparator.comparing(DueSite::dueAt).thenComparingLong(DueSite::id);

    private final Map<Long, Row> rows = new ConcurrentSkipListMap<>();
    private final AtomicLong nextId = new AtomicLong(1);
    private final AtomicInteger saveAttempts = new AtomicInteger();
    private volatile LongPredicate failingSave = id -> false;
    private volatile boolean failingFetch;

    @Override
    public int insertDomains(Collection<String> domains) {
        int inserted = 0;
        for (String domain : domains) {
            if (rows.values().stream().noneMatch(row -> row.domain().equals(domain))) {
                rows.put(nextId.getAndIncrement(), new Row(domain, null, null, null, 0));
                inserted++;
            }
        }
        return inserted;
    }

    @Override
    public List<DueSite> fetchDue(OffsetDateTime dueBy, DueCursor after, int limit) {
        if (failingFetch) {
            throw new IllegalStateException("fetch failed");
        }
        DueSite cursor = new DueSite(after.id(), "cursor", after.dueAt(), 0);
        return rows.entrySet().stream()
                .filter(entry -> entry.getValue().isScheduled())
                .map(entry -> new DueSite(
                        entry.getKey(),
                        entry.getValue().domain(),
                        entry.getValue().dueAt(),
                        entry.getValue().failures()))
                .filter(site -> !site.dueAt().isAfter(dueBy) && DUE_ORDER.compare(site, cursor) > 0)
                .sorted(DUE_ORDER)
                .limit(limit)
                .toList();
    }

    @Override
    public void saveDiscovery(
            long id, DiscoveryResult result, OffsetDateTime discoveredAt, DiscoverySchedule schedule) {
        saveAttempts.incrementAndGet();
        if (failingSave.test(id)) {
            throw new IllegalStateException("save failed for " + id);
        }
        rows.computeIfPresent(
                id,
                (key, row) ->
                        new Row(row.domain(), result, discoveredAt, schedule.nextDiscoveryAt(), schedule.failures()));
    }

    @Override
    public boolean requestEarlyRecheck(long id, OffsetDateTime now) {
        throw new UnsupportedOperationException();
    }

    @Override
    public List<IndexPlanEntry> fetchPage(long offset, int limit) {
        throw new UnsupportedOperationException();
    }

    @Override
    public Optional<IndexPlanEntry> fetchById(long id) {
        throw new UnsupportedOperationException();
    }

    @Override
    public long countAll() {
        throw new UnsupportedOperationException();
    }

    InMemoryIndexPlanRepository withSites(int count) {
        for (int i = 0; i < count; i++) {
            insertDomains(List.of("site" + i + ".test"));
        }
        return this;
    }

    void schedule(String domain, DiscoveryResult result, OffsetDateTime nextDiscoveryAt, int failures) {
        long id = idOf(domain);
        rows.computeIfPresent(
                id, (key, row) -> new Row(row.domain(), result, nextDiscoveryAt, nextDiscoveryAt, failures));
    }

    void failSavesWhere(LongPredicate predicate) {
        failingSave = predicate;
    }

    void failFetches() {
        failingFetch = true;
    }

    int saveAttempts() {
        return saveAttempts.get();
    }

    Row row(String domain) {
        return rows.values().stream()
                .filter(row -> row.domain().equals(domain))
                .findFirst()
                .orElseThrow();
    }

    long idOf(String domain) {
        return rows.entrySet().stream()
                .filter(entry -> entry.getValue().domain().equals(domain))
                .findFirst()
                .orElseThrow()
                .getKey();
    }

    List<Row> rows() {
        return List.copyOf(rows.values());
    }

    long pendingCount() {
        return rows.values().stream().filter(row -> row.result() == null).count();
    }
}
