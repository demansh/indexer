package com.dem.indexer.db.repo;

import com.dem.indexer.db.repo.model.StoredRobots;
import java.time.OffsetDateTime;
import java.util.Optional;

public interface SiteRobotsRepository {

    int upsert(StoredRobots robots);

    int updateValidators(long indexPlanId, String etag, String lastModified, OffsetDateTime fetchedAt);

    Optional<StoredRobots> fetchBySite(long indexPlanId);
}
