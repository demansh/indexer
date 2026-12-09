package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.ClearanceResult;

/**
 * Checks one site for the index plan: finds its canonical root URL and a working robots.txt.
 */
public interface SiteCheckService {

    /**
     * Tries the homepage candidates in order, then fetches {@code robots.txt} under the canonical URL. Requests are
     * sequential and never retried.
     *
     * @param domain a lowercase domain from the index plan
     * @return {@code success} with both URLs, or {@code failed} with a short reason; a robots.txt failure keeps the
     *     canonical URL
     * @throws InterruptedException if the calling thread is interrupted during a request
     */
    ClearanceResult check(String domain) throws InterruptedException;
}
