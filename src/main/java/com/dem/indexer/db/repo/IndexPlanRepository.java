package com.dem.indexer.db.repo;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import java.time.OffsetDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface IndexPlanRepository {

    int insertDomains(Collection<String> domains);

    List<DueSite> fetchDue(OffsetDateTime dueBy, DueCursor after, int limit);

    void saveDiscovery(long id, DiscoveryResult result, OffsetDateTime discoveredAt, DiscoverySchedule schedule);

    boolean requestEarlyRecheck(long id, OffsetDateTime now);

    List<IndexPlanEntry> fetchPage(long offset, int limit);

    Optional<IndexPlanEntry> fetchById(long id);

    long countAll();
}
