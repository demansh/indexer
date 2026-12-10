package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.discovery.model.Homepage;
import com.dem.indexer.discovery.model.RobotsRules;
import com.dem.indexer.discovery.model.SitemapFinderResult;
import java.util.Optional;

/**
 * Finds the real sitemaps of a site: collects candidates from robots.txt, the homepage and guessed paths and keeps
 * the ones whose content is a sitemap.
 */
public interface SitemapFinderService {

    /**
     * Tries the sources in order {@code robots}, {@code html}, {@code guessed} and stops after the first source that
     * gives a valid sitemap. At most {@code max-candidates} candidates are fetched.
     *
     * @param canonicalRoot the canonical root URL of the site, ending with {@code /}
     * @param rules the robots.txt rules of the site: its {@code Sitemap} lines and the paths disallowed for us
     * @param homepage the homepage read by the site check, if any; it is not fetched again
     * @return the valid sitemaps, possibly none, and the counts of rejected candidates
     * @throws InterruptedException if the calling thread is interrupted during a request
     */
    SitemapFinderResult find(String canonicalRoot, RobotsRules rules, Optional<Homepage> homepage)
            throws InterruptedException;
}
