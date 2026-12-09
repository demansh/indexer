package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.discovery.config.ClearanceProperties;
import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.net.URI;
import java.net.http.HttpClient;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultSiteCheckService implements SiteCheckService {

    static final int MAX_HOMEPAGE_BYTES = 1024 * 1024;
    static final int MAX_ROBOTS_TXT_BYTES = 512 * 1024;

    private static final String ROBOTS_PREFIX = "robots_";
    private static final List<String> HTML_SIGNATURES = List.of("<!doctype html", "<html");
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final CandidateUrlStrategy candidateUrlStrategy;
    private final RedirectingFetcher fetcher;

    public DefaultSiteCheckService(
            HttpClient clearanceHttpClient, CandidateUrlStrategy candidateUrlStrategy, ClearanceProperties properties) {
        if (properties.userAgent() == null || properties.userAgent().isBlank()) {
            throw new IllegalStateException("indexer.clearance.user-agent is not set");
        }
        this.candidateUrlStrategy = candidateUrlStrategy;
        this.fetcher = new RedirectingFetcher(clearanceHttpClient, properties);
    }

    @Override
    public ClearanceResult check(String domain) throws InterruptedException {
        String canonicalUrl;
        try {
            canonicalUrl = findCanonicalUrl(domain);
        } catch (FetchException e) {
            return ClearanceResult.failed(null, null, e.failure().reason());
        }
        try {
            return ClearanceResult.success(canonicalUrl, fetchRobotsTxtUrl(canonicalUrl));
        } catch (FetchException e) {
            return ClearanceResult.failed(
                    canonicalUrl, null, e.failure().withPrefix(ROBOTS_PREFIX).reason());
        }
    }

    private String findCanonicalUrl(String domain) throws FetchException, InterruptedException {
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

    private String checkHomepage(URI candidate, Set<String> acceptedHosts) throws FetchException, InterruptedException {
        FetchedResponse fetched = fetcher.fetchOk(candidate);
        if (!acceptedHosts.contains(fetched.uri().getHost().toLowerCase(Locale.ROOT))) {
            fetcher.discard(fetched);
            throw new FetchException(FetchFailure.foreignHost());
        }
        if (!fetched.hasHtmlMediaType()) {
            fetcher.discard(fetched);
            throw new FetchException(FetchFailure.notHtml());
        }
        fetcher.readBody(fetched, MAX_HOMEPAGE_BYTES);
        return rootUrl(fetched.uri());
    }

    private String fetchRobotsTxtUrl(String canonicalUrl) throws FetchException, InterruptedException {
        FetchedResponse fetched = fetcher.fetchOk(URI.create(canonicalUrl + "robots.txt"));
        if (fetched.hasHtmlMediaType()) {
            fetcher.discard(fetched);
            throw new FetchException(FetchFailure.html());
        }
        if (startsLikeHtml(fetcher.readBody(fetched, MAX_ROBOTS_TXT_BYTES))) {
            throw new FetchException(FetchFailure.html());
        }
        return fetched.uri().toString();
    }

    private static String rootUrl(URI uri) {
        String scheme = uri.getScheme().toLowerCase(Locale.ROOT);
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        int port = uri.getPort();
        boolean isDefaultPort =
                port == -1 || (scheme.equals("http") && port == 80) || (scheme.equals("https") && port == 443);
        return scheme + "://" + host + (isDefaultPort ? "" : ":" + port) + "/";
    }

    private static boolean startsLikeHtml(byte[] body) {
        int start = hasUtf8Bom(body) ? UTF8_BOM.length : 0;
        while (start < body.length && Character.isWhitespace(body[start] & 0xFF)) {
            start++;
        }
        int offset = start;
        return HTML_SIGNATURES.stream().anyMatch(signature -> startsWithIgnoreCase(body, offset, signature));
    }

    private static boolean hasUtf8Bom(byte[] body) {
        return body.length >= UTF8_BOM.length
                && body[0] == UTF8_BOM[0]
                && body[1] == UTF8_BOM[1]
                && body[2] == UTF8_BOM[2];
    }

    private static boolean startsWithIgnoreCase(byte[] body, int offset, String signature) {
        if (body.length - offset < signature.length()) {
            return false;
        }
        for (int i = 0; i < signature.length(); i++) {
            if (Character.toLowerCase((char) (body[offset + i] & 0xFF)) != signature.charAt(i)) {
                return false;
            }
        }
        return true;
    }
}
