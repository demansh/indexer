package com.dem.indexer.discovery.model;

import crawlercommons.robots.BaseRobotRules;
import java.time.Duration;
import java.util.List;
import java.util.Objects;
import java.util.Optional;

public final class RobotsRules {

    private final BaseRobotRules rules;
    private final List<String> sitemapUrls;

    public RobotsRules(BaseRobotRules rules, List<String> sitemapUrls) {
        this.rules = Objects.requireNonNull(rules, "rules");
        this.sitemapUrls = List.copyOf(sitemapUrls);
    }

    public boolean isAllowed(String url) {
        return rules.isAllowed(url);
    }

    public Optional<Duration> crawlDelay() {
        long crawlDelayMillis = rules.getCrawlDelay();
        return crawlDelayMillis == BaseRobotRules.UNSET_CRAWL_DELAY || crawlDelayMillis < 0
                ? Optional.empty()
                : Optional.of(Duration.ofMillis(crawlDelayMillis));
    }

    public List<String> sitemapUrls() {
        return sitemapUrls;
    }
}
