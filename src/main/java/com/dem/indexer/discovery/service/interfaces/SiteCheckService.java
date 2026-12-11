package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.discovery.model.SiteCheckOutcome;

/**
 * Checks that a site of the index plan is alive and finds its canonical root URL.
 */
public interface SiteCheckService {

    /**
     * Tries the homepage candidates in order. Requests are sequential and never retried.
     *
     * @param domain a lowercase domain from the index plan
     * @return the canonical root URL with the homepage that was read (final URL and bytes up to the size limit), or
     *     a short failure reason
     * @throws InterruptedException if the calling thread is interrupted during a request
     */
    SiteCheckOutcome check(String domain) throws InterruptedException;
}
