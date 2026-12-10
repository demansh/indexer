package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.RobotsRules;
import java.time.Duration;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import org.junit.jupiter.api.Test;

class DefaultRobotsRulesServiceTest {

    private static final String ROBOTS_URL = "https://www.site.test/robots.txt";
    private static final String USER_AGENT = "Indexer-Bot/0.1 (+https://example.org/bot)";

    private final DefaultRobotsRulesService service = new DefaultRobotsRulesService(properties(USER_AGENT, 50));

    @Test
    void takesProductNameOfUserAgentAsRobotName() {
        // GIVEN user agents with a version, without one and blank
        // WHEN the robot name is derived
        // THEN it is the lowercase product name, and a blank user agent is rejected
        assertThat(DefaultRobotsRulesService.robotName(USER_AGENT)).isEqualTo("indexer-bot");
        assertThat(DefaultRobotsRulesService.robotName("crawler")).isEqualTo("crawler");
        assertThatThrownBy(() -> DefaultRobotsRulesService.robotName(" "))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("indexer.discovery.user-agent");
    }

    @Test
    void groupForOurTokenWinsOverWildcard() {
        // GIVEN a wildcard group and a group for our token
        String body = """
                User-agent: *
                Disallow: /private/

                User-agent: indexer-bot
                Disallow: /drafts/
                """;

        // WHEN the body is parsed
        RobotsRules rules = service.parse(ROBOTS_URL, body);

        // THEN only our group applies
        assertThat(rules.isAllowed("https://www.site.test/private/page")).isTrue();
        assertThat(rules.isAllowed("https://www.site.test/drafts/page")).isFalse();
    }

    @Test
    void wildcardGroupAppliesWithoutOurGroup() {
        // GIVEN only a wildcard group
        String body = "User-agent: *\nDisallow: /private/\n";

        // WHEN the body is parsed
        RobotsRules rules = service.parse(ROBOTS_URL, body);

        // THEN the wildcard rules apply to us
        assertThat(rules.isAllowed("https://www.site.test/private/page")).isFalse();
        assertThat(rules.isAllowed("https://www.site.test/public")).isTrue();
    }

    @Test
    void disallowAllForUsOnly() {
        // GIVEN a file that disallows everything for our token and nothing for others
        String body = """
                User-agent: indexer-bot
                Disallow: /

                User-agent: *
                Disallow:
                """;

        // WHEN the body is parsed
        RobotsRules rules = service.parse(ROBOTS_URL, body);

        // THEN nothing is allowed for us
        assertThat(rules.isAllowed("https://www.site.test/")).isFalse();
        assertThat(rules.isAllowed("https://www.site.test/sitemap.xml")).isFalse();
    }

    @Test
    void readsCrawlDelay() {
        // GIVEN a group with a crawl delay and a file without one
        RobotsRules withDelay = service.parse(ROBOTS_URL, "User-agent: *\nCrawl-delay: 5\nDisallow:\n");
        RobotsRules withoutDelay = service.parse(ROBOTS_URL, "User-agent: *\nDisallow:\n");

        // WHEN the crawl delay is read
        // THEN it is present only when declared
        assertThat(withDelay.crawlDelay()).contains(Duration.ofSeconds(5));
        assertThat(withoutDelay.crawlDelay()).isEmpty();
    }

    @Test
    void resolvesRelativeSitemapsAndRemovesDuplicatesInFileOrder() {
        // GIVEN absolute, relative, duplicate and non-http Sitemap lines
        String body = """
                Sitemap: https://cdn.other.test/sitemap.xml
                User-agent: *
                Disallow:
                Sitemap: /sitemap_index.xml
                Sitemap: https://cdn.other.test/sitemap.xml
                Sitemap: ftp://www.site.test/sitemap.xml
                Sitemap: https://www.site.test/sitemap_index.xml
                """;

        // WHEN the body is parsed
        RobotsRules rules = service.parse(ROBOTS_URL, body);

        // THEN http(s) URLs are kept once each in file order, the relative one resolved
        assertThat(rules.sitemapUrls())
                .containsExactly("https://cdn.other.test/sitemap.xml", "https://www.site.test/sitemap_index.xml");
    }

    @Test
    void capsSitemapsAtMaxRobotsSitemaps() {
        // GIVEN a cap of 3 and five distinct Sitemap lines
        DefaultRobotsRulesService capped = new DefaultRobotsRulesService(properties(USER_AGENT, 3));
        String body = IntStream.rangeClosed(1, 5)
                .mapToObj(i -> "Sitemap: https://www.site.test/sitemap" + i + ".xml")
                .collect(Collectors.joining("\n"));

        // WHEN the body is parsed
        RobotsRules rules = capped.parse(ROBOTS_URL, body);

        // THEN only the first three are kept
        assertThat(rules.sitemapUrls())
                .containsExactly(
                        "https://www.site.test/sitemap1.xml",
                        "https://www.site.test/sitemap2.xml",
                        "https://www.site.test/sitemap3.xml");
    }

    @Test
    void emptyBodyAllowsEverything() {
        // GIVEN an empty body
        // WHEN it is parsed
        RobotsRules rules = service.parse(ROBOTS_URL, "");

        // THEN everything is allowed, with no crawl delay and no sitemaps
        assertThat(rules.isAllowed("https://www.site.test/any/path")).isTrue();
        assertThat(rules.crawlDelay()).isEmpty();
        assertThat(rules.sitemapUrls()).isEmpty();
    }

    static DiscoveryProperties properties(String userAgent, int maxRobotsSitemaps) {
        Duration timeout = Duration.ofMillis(500);
        return new DiscoveryProperties(
                null,
                1,
                Duration.ofSeconds(2),
                timeout,
                timeout,
                userAgent,
                false,
                1,
                1,
                1,
                timeout,
                1,
                Duration.ofDays(30),
                Duration.ofDays(1),
                Duration.ofDays(7),
                Duration.ofDays(90),
                6,
                0.1,
                Duration.ofMinutes(5),
                maxRobotsSitemaps);
    }
}
