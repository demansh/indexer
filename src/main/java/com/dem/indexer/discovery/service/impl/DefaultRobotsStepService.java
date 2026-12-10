package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.model.RobotsFetchResult;
import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import com.dem.indexer.discovery.service.interfaces.RobotsRulesService;
import com.dem.indexer.discovery.service.interfaces.RobotsStepService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultRobotsStepService implements RobotsStepService {

    static final int MAX_ROBOTS_TXT_BYTES = 512 * 1024;

    private static final String ROBOTS_PREFIX = "robots_";
    private static final String ROBOTS_TXT = "robots.txt";
    private static final int HTTP_NOT_MODIFIED = 304;
    private static final List<String> HTML_SIGNATURES = List.of("<!doctype html", "<html");
    private static final byte[] UTF8_BOM = {(byte) 0xEF, (byte) 0xBB, (byte) 0xBF};

    private final RedirectingFetcher fetcher;
    private final RobotsRulesService rulesService;

    public DefaultRobotsStepService(
            HttpClient discoveryHttpClient, RobotsRulesService rulesService, DiscoveryProperties properties) {
        this.fetcher = new RedirectingFetcher(discoveryHttpClient, properties);
        this.rulesService = rulesService;
    }

    @Override
    public RobotsStepOutcome run(String canonicalRoot, Optional<StoredRobots> stored) throws InterruptedException {
        Objects.requireNonNull(canonicalRoot, "canonicalRoot");
        Objects.requireNonNull(stored, "stored");
        URI robotsTxtUri = URI.create(canonicalRoot + ROBOTS_TXT);
        FetchedResponse fetched;
        try {
            fetched = fetcher.fetch(robotsTxtUri, conditionalRequest(stored));
        } catch (FetchException e) {
            return fetchFailed(robotsTxtUri, e.failure());
        }
        if (fetched.status() == HTTP_NOT_MODIFIED && fetched.wasConditional()) {
            return notModified(fetched, stored.orElseThrow());
        }
        if (RobotsFetchResult.isSuccess(fetched.status())) {
            return fetchedBody(fetched);
        }
        fetcher.discard(fetched);
        return RobotsStepOutcome.failed(observed(fetched, null, false), prefixed(FetchFailure.http(fetched.status())));
    }

    private static ConditionalRequest conditionalRequest(Optional<StoredRobots> stored) {
        return stored.filter(robots -> robots.body() != null)
                .map(robots -> ConditionalRequest.of(URI.create(robots.url()), robots.etag(), robots.lastModified()))
                .orElse(ConditionalRequest.NONE);
    }

    private RobotsStepOutcome notModified(FetchedResponse fetched, StoredRobots stored) {
        fetcher.discard(fetched);
        return RobotsStepOutcome.success(
                observed(fetched, null, false), rulesService.parse(stored.url(), stored.body()));
    }

    private RobotsStepOutcome fetchedBody(FetchedResponse fetched) throws InterruptedException {
        ReadBody body;
        try {
            body = fetcher.readBodyMarkingTruncation(fetched, MAX_ROBOTS_TXT_BYTES);
        } catch (FetchException e) {
            return fetchFailed(fetched.uri(), e.failure());
        }
        String text = new String(body.bytes(), StandardCharsets.UTF_8);
        RobotsFetchResult observed = observed(fetched, text, body.truncated());
        if (fetched.hasHtmlMediaType() || startsLikeHtml(body.bytes())) {
            return RobotsStepOutcome.failed(observed, prefixed(FetchFailure.html()));
        }
        return RobotsStepOutcome.success(observed, rulesService.parse(observed.url(), text));
    }

    private static RobotsStepOutcome fetchFailed(URI uri, FetchFailure failure) {
        return RobotsStepOutcome.failed(RobotsFetchResult.error(uri.toString(), failure.reason()), prefixed(failure));
    }

    private static RobotsFetchResult observed(FetchedResponse fetched, String body, boolean bodyTruncated) {
        return RobotsFetchResult.response(
                fetched.uri().toString(),
                fetched.status(),
                body,
                bodyTruncated,
                fetched.header("ETag").orElse(null),
                fetched.header("Last-Modified").orElse(null));
    }

    private static String prefixed(FetchFailure failure) {
        return failure.withPrefix(ROBOTS_PREFIX).reason();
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
