package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.RobotsFetchResult;
import com.dem.indexer.db.repo.model.StoredRobots;
import java.util.Optional;

/**
 * Stores the robots.txt of a site of the index plan and tells when it has to be fetched again.
 */
public interface RobotsStorageService {

    /**
     * Stores the result of a robots.txt fetch, joining an outer transaction if present. {@code fetched_at} is set to
     * now; {@code changed_at} is set to now only when the site had no robots.txt or its status or content changed.
     */
    StoredRobots save(long indexPlanId, RobotsFetchResult result);

    /**
     * Records that robots.txt was answered with {@code 304}: moves {@code fetched_at} to now and replaces the
     * validators that the response returned. Returns {@code false} when the site has no stored robots.txt.
     */
    boolean confirmNotModified(long indexPlanId, String etag, String lastModified);

    /**
     * Returns the stored robots.txt of the site, empty if it was never fetched.
     */
    Optional<StoredRobots> fetch(long indexPlanId);

    /**
     * Tells whether the robots.txt of the site was never fetched or was fetched longer than {@code max-age} ago.
     */
    boolean needsRefresh(long indexPlanId);

    /**
     * Tells whether the stored robots.txt was fetched longer than {@code max-age} ago.
     */
    boolean isStale(StoredRobots stored);
}
