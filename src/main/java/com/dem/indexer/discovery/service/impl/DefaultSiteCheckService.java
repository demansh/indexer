package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.Homepage;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import com.dem.indexer.discovery.model.SiteCheckOutcome;
import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import com.dem.indexer.discovery.service.interfaces.RobotsStepService;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultSiteCheckService implements SiteCheckService {

    static final int MAX_HOMEPAGE_BYTES = 1024 * 1024;

    private final CandidateUrlStrategy candidateUrlStrategy;
    private final RobotsStepService robotsStepService;
    private final RedirectingFetcher fetcher;

    public DefaultSiteCheckService(
            HttpClient discoveryHttpClient,
            CandidateUrlStrategy candidateUrlStrategy,
            RobotsStepService robotsStepService,
            DiscoveryProperties properties) {
        this.candidateUrlStrategy = candidateUrlStrategy;
        this.robotsStepService = robotsStepService;
        this.fetcher = new RedirectingFetcher(discoveryHttpClient, properties);
    }

    @Override
    public DiscoveryResult check(String domain) throws InterruptedException {
        return inspect(domain).result();
    }

    @Override
    public SiteCheckOutcome inspect(String domain) throws InterruptedException {
        Homepage homepage;
        try {
            homepage = findHomepage(domain);
        } catch (FetchException e) {
            return SiteCheckOutcome.withoutHomepage(
                    DiscoveryResult.failed(null, null, e.failure().reason()));
        }
        String canonicalUrl = rootUrl(URI.create(homepage.finalUrl()));
        RobotsStepOutcome robots = robotsStepService.run(canonicalUrl, Optional.empty());
        DiscoveryResult result = robots.isSuccess()
                ? DiscoveryResult.success(canonicalUrl, robots.observed().url())
                : DiscoveryResult.failed(canonicalUrl, null, robots.failureReason());
        return SiteCheckOutcome.withHomepage(result, homepage);
    }

    private Homepage findHomepage(String domain) throws FetchException, InterruptedException {
        Set<String> acceptedHosts = Set.of(domain, "www." + domain);
        FetchFailure furthest = null;
        for (URI candidate : candidates(domain)) {
            try {
                return checkHomepage(candidate, acceptedHosts);
            } catch (FetchException e) {
                if (furthest == null || e.failure().isFurtherThan(furthest)) {
                    furthest = e.failure();
                }
            }
        }
        throw new FetchException(furthest == null ? FetchFailure.dns() : furthest);
    }

    private List<URI> candidates(String domain) throws FetchException {
        try {
            return candidateUrlStrategy.candidates(domain);
        } catch (IllegalArgumentException e) {
            throw new FetchException(FetchFailure.dns());
        }
    }

    private Homepage checkHomepage(URI candidate, Set<String> acceptedHosts)
            throws FetchException, InterruptedException {
        FetchedResponse fetched = fetcher.fetchOk(candidate);
        if (!acceptedHosts.contains(fetched.uri().getHost().toLowerCase(Locale.ROOT))) {
            fetcher.discard(fetched);
            throw new FetchException(FetchFailure.foreignHost());
        }
        if (!fetched.hasHtmlMediaType()) {
            fetcher.discard(fetched);
            throw new FetchException(FetchFailure.notHtml());
        }
        return new Homepage(fetched.uri().toString(), fetcher.readBody(fetched, MAX_HOMEPAGE_BYTES));
    }

    private static String rootUrl(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean isDefaultPort =
                port == -1 || (scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443);
        return scheme + "://" + host + (isDefaultPort ? "" : ":" + port) + "/";
    }
}
