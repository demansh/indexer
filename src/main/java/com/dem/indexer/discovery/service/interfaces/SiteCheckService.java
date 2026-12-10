package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.discovery.model.SiteCheckOutcome;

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
    DiscoveryResult check(String domain) throws InterruptedException;

    /**
     * Same as {@link #check(String)}, and also returns the homepage that was read: its final URL and the bytes read up
     * to the size limit. An implementation that reads the homepage returns it once a candidate passed the homepage checks.
     *
     * @throws InterruptedException if the calling thread is interrupted during a request
     */
    default SiteCheckOutcome inspect(String domain) throws InterruptedException {
        return SiteCheckOutcome.withoutHomepage(check(domain));
    }
}
