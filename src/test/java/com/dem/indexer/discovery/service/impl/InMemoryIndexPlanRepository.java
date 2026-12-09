package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.db.repo.model.PendingSite;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentSkipListMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.LongPredicate;

final class InMemoryIndexPlanRepository implements IndexPlanRepository {

    record Row(String domain, ClearanceResult result, OffsetDateTime clearedAt) {}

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
                rows.put(nextId.getAndIncrement(), new Row(domain, null, null));
                inserted++;
            }
        }
        return inserted;
    }

    @Override
    public List<PendingSite> fetchPending(long afterId, int limit) {
        if (failingFetch) {
            throw new IllegalStateException("fetch failed");
        }
        return rows.entrySet().stream()
                .filter(entry -> entry.getKey() > afterId && entry.getValue().result() == null)
                .limit(limit)
                .map(entry -> new PendingSite(entry.getKey(), entry.getValue().domain()))
                .toList();
    }

    @Override
    public void saveClearance(long id, ClearanceResult result, OffsetDateTime clearedAt) {
        saveAttempts.incrementAndGet();
        if (failingSave.test(id)) {
            throw new IllegalStateException("save failed for " + id);
        }
        rows.computeIfPresent(id, (key, row) -> new Row(row.domain(), result, clearedAt));
    }

    @Override
    public List<IndexPlanEntry> fetchPage(long offset, int limit) {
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
