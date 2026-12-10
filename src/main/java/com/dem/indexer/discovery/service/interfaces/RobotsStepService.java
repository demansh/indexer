package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import java.util.Optional;

/**
 * Runs the robots.txt step of discovery: fetches robots.txt of a site, validates and parses it. Nothing is saved.
 */
public interface RobotsStepService {

    /**
     * Fetches {@code robots.txt} under the canonical root, conditionally when {@code stored} has a body and
     * validators for the same URL. A {@code 304} reuses the stored body.
     *
     * @param canonicalRoot the canonical root URL of the site, ending with {@code /}
     * @param stored the robots.txt stored for the site by an earlier discovery, if any
     * @return success with the rules, or a {@code robots_*} failure reason; the observed fetch result in both cases
     * @throws InterruptedException if the calling thread is interrupted during a request
     */
    RobotsStepOutcome run(String canonicalRoot, Optional<StoredRobots> stored) throws InterruptedException;
}
