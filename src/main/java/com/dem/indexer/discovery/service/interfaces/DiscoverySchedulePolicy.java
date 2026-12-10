package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import java.time.OffsetDateTime;

/**
 * Decides when a site is discovered next from the result of its latest discovery.
 */
public interface DiscoverySchedulePolicy {

    /**
     * @param result the result of the discovery that has just finished
     * @param previousFailures consecutive failures before this discovery
     * @param now the time the result is saved at
     * @return the next discovery time with a random jitter, or no time once the site is retired, and the new number
     *     of consecutive failures
     */
    DiscoverySchedule next(DiscoveryResult result, int previousFailures, OffsetDateTime now);
}
