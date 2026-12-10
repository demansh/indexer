package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.config.SitemapFinderProperties;
import com.dem.indexer.discovery.model.Homepage;
import com.dem.indexer.discovery.model.RobotsRules;
import com.dem.indexer.discovery.model.SitemapFinderResult;
import com.dem.indexer.discovery.model.SitemapRejection;
import com.dem.indexer.discovery.service.interfaces.SitemapFinderService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultSitemapFinderService implements SitemapFinderService {

    private static final Logger log = LoggerFactory.getLogger(DefaultSitemapFinderService.class);
    private static final Set<String> URL_SCHEMES = Set.of("http", "https");
    private static final String SITEMAP_REL = "sitemap";

    private final RedirectingFetcher fetcher;
    private final SitemapFinderProperties properties;

    public DefaultSitemapFinderService(
            HttpClient discoveryHttpClient,
            DiscoveryProperties discoveryProperties,
            SitemapFinderProperties properties) {
        this.fetcher = new RedirectingFetcher(discoveryHttpClient, discoveryProperties);
        this.properties = properties;
    }

    @Override
    public SitemapFinderResult find(String canonicalRoot, RobotsRules rules, Optional<Homepage> homepage)
            throws InterruptedException {
        Objects.requireNonNull(rules, "rules");
        Objects.requireNonNull(homepage, "homepage");
        URI root = URI.create(Objects.requireNonNull(canonicalRoot, "canonicalRoot"));
        Search search = new Search(SiteHosts.of(root.getHost()));
        for (String url : rules.sitemapUrls()) {
            search.validate(url, SitemapSource.ROBOTS, false);
        }
        if (search.hasFound()) {
            return search.result();
        }
        for (String url :
                homepage.map(DefaultSitemapFinderService::linkedSitemaps).orElse(List.of())) {
            search.validate(url, SitemapSource.HTML, true);
        }
        if (search.hasFound()) {
            return search.result();
        }
        for (String path : properties.sitemapPaths()) {
            String url = root.resolve(path).toString();
            if (!rules.isAllowed(url)) {
                search.reject(SitemapRejection.DISALLOWED);
                continue;
            }
            search.validate(url, SitemapSource.GUESSED, true);
            if (search.hasFound()) {
                break;
            }
        }
        return search.result();
    }

    private static List<String> linkedSitemaps(Homepage homepage) {
        Document document = Jsoup.parse(new String(homepage.body(), StandardCharsets.UTF_8), homepage.finalUrl());
        return document.select("link[rel][href]").stream()
                .filter(link -> hasRelToken(link.attr("rel")))
                .map(link -> link.absUrl("href"))
                .filter(url -> !url.isEmpty())
                .distinct()
                .toList();
    }

    private static boolean hasRelToken(String rel) {
        for (String token : rel.strip().split("\\s+")) {
            if (token.equalsIgnoreCase(SITEMAP_REL)) {
                return true;
            }
        }
        return false;
    }

    private final class Search {

        private final SiteHosts siteHosts;
        private final Map<String, FoundSitemap> found = new LinkedHashMap<>();
        private final Map<SitemapRejection, Integer> rejections = new EnumMap<>(SitemapRejection.class);
        private final Set<String> tried = new HashSet<>();
        private int remainingCandidates = properties.maxCandidates();
        private boolean isBudgetLogged;

        private Search(SiteHosts siteHosts) {
            this.siteHosts = siteHosts;
        }

        boolean hasFound() {
            return !found.isEmpty();
        }

        SitemapFinderResult result() {
            return new SitemapFinderResult(List.copyOf(found.values()), rejections);
        }

        void reject(SitemapRejection rejection) {
            rejections.merge(rejection, 1, Integer::sum);
        }

        void validate(String url, SitemapSource source, boolean isSiteHostOnly) throws InterruptedException {
            Optional<URI> candidate = parseHttpUrl(url);
            if (candidate.isEmpty()) {
                reject(SitemapRejection.NOT_SITEMAP);
                return;
            }
            URI uri = candidate.get();
            if (!tried.add(uri.toString())) {
                return;
            }
            Optional<SitemapRejection> hostRejection = hostRejection(uri, isSiteHostOnly);
            if (hostRejection.isPresent()) {
                reject(hostRejection.get());
                return;
            }
            if (remainingCandidates <= 0) {
                logBudgetExhausted();
                return;
            }
            remainingCandidates--;
            fetchAndClassify(uri, source, isSiteHostOnly);
        }

        private void fetchAndClassify(URI uri, SitemapSource source, boolean isSiteHostOnly)
                throws InterruptedException {
            try {
                FetchedResponse fetched = fetcher.fetchOk(uri);
                Optional<SitemapRejection> hostRejection = hostRejection(fetched.uri(), isSiteHostOnly);
                if (hostRejection.isPresent()) {
                    fetcher.discard(fetched);
                    reject(hostRejection.get());
                    return;
                }
                Optional<SitemapKind> kind = SitemapContent.detectKind(content(fetched));
                if (kind.isEmpty()) {
                    reject(SitemapRejection.NOT_SITEMAP);
                    return;
                }
                String finalUrl = fetched.uri().toString();
                found.putIfAbsent(finalUrl, new FoundSitemap(finalUrl, source, kind.get()));
            } catch (FetchException e) {
                reject(SitemapRejection.NOT_SITEMAP);
            }
        }

        private byte[] content(FetchedResponse fetched) throws FetchException, InterruptedException {
            int limit = properties.validationReadLimitBytes();
            byte[] raw = fetcher.readBody(fetched, limit);
            return SitemapContent.isGzip(raw) ? SitemapContent.decompressPrefix(raw, limit) : raw;
        }

        private Optional<SitemapRejection> hostRejection(URI uri, boolean isSiteHostOnly) {
            return isSiteHostOnly ? siteHosts.rejection(uri.getHost()) : Optional.empty();
        }

        private void logBudgetExhausted() {
            if (!isBudgetLogged) {
                isBudgetLogged = true;
                log.debug(
                        "Stopped validating sitemaps of {} after {} candidates",
                        siteHosts.bareHost(),
                        properties.maxCandidates());
            }
        }
    }

    private static Optional<URI> parseHttpUrl(String url) {
        try {
            URI uri = new URI(url.strip());
            if (uri.getScheme() == null
                    || !URL_SCHEMES.contains(uri.getScheme().toLowerCase(Locale.ROOT))
                    || uri.getHost() == null) {
                return Optional.empty();
            }
            return Optional.of(uri);
        } catch (URISyntaxException e) {
            return Optional.empty();
        }
    }
}
