package com.dem.indexer.db.repo;

import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.db.repo.model.PendingSite;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;

public interface IndexPlanRepository {

    int insertDomains(Collection<String> domains);

    List<PendingSite> fetchPending(long afterId, int limit);

    void saveClearance(long id, ClearanceResult result, OffsetDateTime clearedAt);

    List<IndexPlanEntry> fetchPage(long offset, int limit);

    long countAll();
}
