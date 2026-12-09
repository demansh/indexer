package com.dem.indexer.discovery.service.interfaces;

import java.net.URI;
import java.util.List;

/**
 * Builds the homepage URLs that the site checker tries for a domain.
 */
public interface CandidateUrlStrategy {

    /**
     * @param domain a lowercase domain from the index plan
     * @return homepage URLs in order of preference; the first one that passes the checks wins
     * @throws IllegalArgumentException if the domain cannot form a URL
     */
    List<URI> candidates(String domain);
}
