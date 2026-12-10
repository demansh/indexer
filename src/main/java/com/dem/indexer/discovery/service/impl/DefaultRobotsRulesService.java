package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.RobotsRules;
import com.dem.indexer.discovery.service.interfaces.RobotsRulesService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import crawlercommons.robots.BaseRobotRules;
import crawlercommons.robots.SimpleRobotRulesParser;
import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultRobotsRulesService implements RobotsRulesService {

    private static final Logger log = LoggerFactory.getLogger(DefaultRobotsRulesService.class);
    private static final String CONTENT_TYPE = "text/plain";
    private static final Set<String> SITEMAP_SCHEMES = Set.of("http", "https");

    private final String robotName;
    private final int maxSitemaps;

    public DefaultRobotsRulesService(DiscoveryProperties properties) {
        this.robotName = robotName(properties.userAgent());
        this.maxSitemaps = properties.maxRobotsSitemaps();
    }

    @Override
    public RobotsRules parse(String robotsTxtUrl, String body) {
        URI base = URI.create(robotsTxtUrl);
        BaseRobotRules rules = new SimpleRobotRulesParser()
                .parseContent(robotsTxtUrl, body.getBytes(StandardCharsets.UTF_8), CONTENT_TYPE, List.of(robotName));
        return new RobotsRules(rules, sitemapUrls(base, rules.getSitemaps()));
    }

    static String robotName(String userAgent) {
        if (userAgent == null || userAgent.isBlank()) {
            throw new IllegalStateException("indexer.discovery.user-agent is not set");
        }
        String product = userAgent.strip().split("[/\\s]", 2)[0];
        if (product.isEmpty()) {
            throw new IllegalStateException("indexer.discovery.user-agent has no product token: " + userAgent);
        }
        return product.toLowerCase(Locale.ROOT);
    }

    private List<String> sitemapUrls(URI base, List<String> declared) {
        Set<String> unique = new LinkedHashSet<>();
        declared.stream().flatMap(url -> resolve(base, url).stream()).forEach(unique::add);
        List<String> sitemaps = List.copyOf(unique);
        if (sitemaps.size() <= maxSitemaps) {
            return sitemaps;
        }
        log.info(
                "Dropped {} of {} Sitemap lines of {} over the limit of {}",
                sitemaps.size() - maxSitemaps,
                sitemaps.size(),
                base,
                maxSitemaps);
        return sitemaps.subList(0, maxSitemaps);
    }

    private static Optional<String> resolve(URI base, String url) {
        try {
            URI resolved = base.resolve(new URI(url.strip()));
            String scheme = resolved.getScheme();
            if (scheme == null
                    || !SITEMAP_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT))
                    || resolved.getHost() == null) {
                return Optional.empty();
            }
            return Optional.of(resolved.toString());
        } catch (URISyntaxException | IllegalArgumentException e) {
            return Optional.empty();
        }
    }
}
