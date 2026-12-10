package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.discovery.model.RobotsRules;

/**
 * Parses a robots.txt body into the rules for our User-Agent token and the declared sitemaps.
 */
public interface RobotsRulesService {

    /**
     * Builds the rules from a robots.txt body. {@code Sitemap} URLs are resolved against {@code robotsTxtUrl}, kept
     * only for {@code http}/{@code https}, deduplicated in file order and capped at {@code max-robots-sitemaps}.
     */
    RobotsRules parse(String robotsTxtUrl, String body);
}
