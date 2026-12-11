package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.dem.indexer.db.repo.model.RobotsFetchResult;
import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.RobotsStepOutcome;
import java.io.IOException;
import java.io.OutputStream;
import java.net.http.HttpClient;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DefaultRobotsStepServiceTest {

    private static final String USER_AGENT = "indexer-bot/1.0 (+https://example.org/bot)";
    private static final String ETAG = "\"v1\"";
    private static final String LAST_MODIFIED = "Wed, 09 Dec 2026 10:00:00 GMT";
    private static final String NEW_ETAG = "\"v2\"";
    private static final String BODY = "User-agent: *\nDisallow: /private/\nSitemap: /sitemap.xml\n";
    private static final long SLOW_MILLIS = 3_000;
    private static final OffsetDateTime FETCHED_AT = OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC);

    private final DiscoveryProperties properties = DefaultRobotsRulesServiceTest.properties(USER_AGENT, 50);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(properties.connectTimeout())
            .build();
    private final DefaultRobotsStepService service =
            new DefaultRobotsStepService(httpClient, new DefaultRobotsRulesService(properties), properties);
    private final List<MockSite> sites = new ArrayList<>();

    @AfterEach
    void tearDown() {
        sites.forEach(MockSite::close);
        httpClient.shutdownNow();
    }

    @Test
    void firstFetchSendsNoValidatorsAndReturnsRulesWithValidators() throws InterruptedException {
        // GIVEN a robots.txt with an ETag and Last-Modified
        MockSite site = site().on("/robots.txt", exchange -> {
            exchange.getResponseHeaders().add("ETag", ETAG);
            exchange.getResponseHeaders().add("Last-Modified", LAST_MODIFIED);
            MockSite.respond(exchange, 200, "text/plain", BODY);
        });

        // WHEN the step runs without a stored row
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN a plain request is sent and the rules and validators are returned
        assertThat(site.requests()).singleElement().satisfies(request -> {
            assertThat(request.ifNoneMatch()).isNull();
            assertThat(request.ifModifiedSince()).isNull();
            assertThat(request.userAgent()).isEqualTo(USER_AGENT);
        });
        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.isNotModified()).isFalse();
        assertThat(outcome.observed())
                .isEqualTo(RobotsFetchResult.response(robotsUrl(site), 200, BODY, false, ETAG, LAST_MODIFIED));
        assertThat(outcome.rules().isAllowed(site.rootUrl() + "private/a")).isFalse();
        assertThat(outcome.rules().sitemapUrls()).containsExactly(site.rootUrl() + "sitemap.xml");
    }

    @Test
    void storedRowSendsValidatorsAndNotModifiedUsesStoredBody() throws InterruptedException {
        // GIVEN a stored robots.txt and a server that answers 304 to its ETag
        MockSite site = site().on("/robots.txt", exchange -> {
            if (ETAG.equals(exchange.getRequestHeaders().getFirst("If-None-Match"))) {
                exchange.getResponseHeaders().add("ETag", NEW_ETAG);
                exchange.sendResponseHeaders(304, -1);
                exchange.close();
                return;
            }
            MockSite.respond(exchange, 200, "text/plain", "User-agent: *\nDisallow:\n");
        });

        // WHEN the step runs with the stored row
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.of(stored(robotsUrl(site), BODY)));

        // THEN both validators are sent and the rules come from the stored body
        assertThat(site.requests()).singleElement().satisfies(request -> {
            assertThat(request.ifNoneMatch()).isEqualTo(ETAG);
            assertThat(request.ifModifiedSince()).isEqualTo(LAST_MODIFIED);
        });
        assertThat(outcome.isNotModified()).isTrue();
        assertThat(outcome.observed())
                .isEqualTo(RobotsFetchResult.response(robotsUrl(site), 304, null, false, NEW_ETAG, null));
        assertThat(outcome.rules().isAllowed(site.rootUrl() + "private/a")).isFalse();
        assertThat(outcome.rules().sitemapUrls()).containsExactly(site.rootUrl() + "sitemap.xml");
    }

    @Test
    void validatorsGoToTheStoredUrlAfterRedirect() throws InterruptedException {
        // GIVEN a robots.txt that redirects and a stored row for the redirect target
        MockSite site = site().redirect("/robots.txt", 301, "/static/robots.txt")
                .on("/static/robots.txt", exchange -> {
                    exchange.sendResponseHeaders(304, -1);
                    exchange.close();
                });
        String storedUrl = site.rootUrl() + "static/robots.txt";

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.of(stored(storedUrl, BODY)));

        // THEN only the request to the stored URL is conditional and the stored body is used
        assertThat(site.requests())
                .extracting(MockSite.Request::path, MockSite.Request::ifNoneMatch)
                .containsExactly(tuple("/robots.txt", null), tuple("/static/robots.txt", ETAG));
        assertThat(outcome.isNotModified()).isTrue();
        assertThat(outcome.observed().url()).isEqualTo(storedUrl);
    }

    @Test
    void storedRowWithAnotherUrlGivesPlainRequest() throws InterruptedException {
        // GIVEN a stored row for a robots.txt URL of another canonical root
        MockSite site = site().robotsTxt();

        // WHEN the step runs
        RobotsStepOutcome outcome =
                service.run(site.rootUrl(), Optional.of(stored("https://www.other.test/robots.txt", BODY)));

        // THEN no validators are sent and the fresh body is used
        assertThat(site.requests()).singleElement().satisfies(request -> {
            assertThat(request.ifNoneMatch()).isNull();
            assertThat(request.ifModifiedSince()).isNull();
        });
        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.observed().httpStatus()).isEqualTo(200);
        assertThat(outcome.rules().isAllowed(site.rootUrl() + "private/a")).isTrue();
    }

    @Test
    void storedRowWithoutBodyGivesPlainRequest() throws InterruptedException {
        // GIVEN a stored 404 row with validators for the same URL
        MockSite site = site().robotsTxt();
        StoredRobots notFound = new StoredRobots(
                1, robotsUrl(site), 404, null, null, false, null, ETAG, LAST_MODIFIED, FETCHED_AT, FETCHED_AT);

        // WHEN the step runs
        service.run(site.rootUrl(), Optional.of(notFound));

        // THEN no validators are sent, since there is no body to reuse
        assertThat(site.requests())
                .singleElement()
                .satisfies(request -> assertThat(request.ifNoneMatch()).isNull());
    }

    @Test
    void unsolicitedNotModifiedFails() throws InterruptedException {
        // GIVEN a server that answers 304 to a plain request
        MockSite site = site().on("/robots.txt", exchange -> {
            exchange.sendResponseHeaders(304, -1);
            exchange.close();
        });

        // WHEN the step runs without a stored row
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN the step fails like any other non-2xx status
        assertThat(outcome.failureReason()).isEqualTo("robots_http_304");
    }

    @Test
    void notFoundFailsWithoutBody() throws InterruptedException {
        // GIVEN a site without robots.txt
        MockSite site = site();

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN it fails with robots_http_404 and records the status without a body
        assertThat(outcome.failureReason()).isEqualTo("robots_http_404");
        assertThat(outcome.observed())
                .isEqualTo(RobotsFetchResult.response(robotsUrl(site), 404, null, false, null, null));
    }

    @Test
    void serverErrorFails() throws InterruptedException {
        // GIVEN a robots.txt answering 503
        MockSite site =
                site().on("/robots.txt", exchange -> MockSite.respond(exchange, 503, "text/plain", "maintenance"));

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN it fails with robots_http_503
        assertThat(outcome.failureReason()).isEqualTo("robots_http_503");
        assertThat(outcome.observed().httpStatus()).isEqualTo(503);
        assertThat(outcome.observed().body()).isNull();
    }

    @Test
    void htmlBodyFailsAndKeepsObservedBody() throws InterruptedException {
        // GIVEN an HTML stub served as text/plain
        String html = "\n <!DOCTYPE html><html><body>Not found</body></html>";
        MockSite site = site().on("/robots.txt", exchange -> MockSite.respond(exchange, 200, "text/plain", html));

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN it fails with robots_html and the observed 200 keeps the body
        assertThat(outcome.failureReason()).isEqualTo("robots_html");
        assertThat(outcome.observed())
                .isEqualTo(RobotsFetchResult.response(robotsUrl(site), 200, html, false, null, null));
    }

    @Test
    void htmlMediaTypeFails() throws InterruptedException {
        // GIVEN a robots.txt served as text/html
        MockSite site =
                site().on("/robots.txt", exchange -> MockSite.respond(exchange, 200, "text/html", "User-agent: *"));

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN it fails with robots_html
        assertThat(outcome.failureReason()).isEqualTo("robots_html");
    }

    @Test
    void timeoutFailsWithFetchError() throws InterruptedException {
        // GIVEN a robots.txt that delays its headers past the timeout
        MockSite site = site().on("/robots.txt", exchange -> {
            sleep(SLOW_MILLIS);
            MockSite.respond(exchange, 200, "text/plain", BODY);
        });

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN it fails with robots_timeout and records a fetch error
        assertThat(outcome.failureReason()).isEqualTo("robots_timeout");
        assertThat(outcome.observed()).isEqualTo(RobotsFetchResult.error(robotsUrl(site), "timeout"));
    }

    @Test
    void bodyOverLimitIsCutAndMarkedTruncated() throws InterruptedException {
        // GIVEN a robots.txt twice the read limit
        int limit = DefaultRobotsStepService.MAX_ROBOTS_TXT_BYTES;
        MockSite site = site().on(
                        "/robots.txt",
                        exchange -> MockSite.streamBytes(exchange, "text/plain", "User-agent: *\n", 2 * limit));

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN the body is cut at the limit and marked truncated
        assertThat(outcome.isSuccess()).isTrue();
        assertThat(outcome.observed().body()).hasSize(limit);
        assertThat(outcome.observed().bodyTruncated()).isTrue();
    }

    @Test
    void htmlBodyOverLimitFailsAndIsMarkedTruncated() throws InterruptedException {
        // GIVEN an HTML page twice the read limit served as text/plain
        int limit = DefaultRobotsStepService.MAX_ROBOTS_TXT_BYTES;
        MockSite site = site().on(
                        "/robots.txt",
                        exchange -> MockSite.streamBytes(exchange, "text/plain", "<!doctype html>", 2 * limit));

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN it fails with robots_html and the observed body is cut at the limit
        assertThat(outcome.failureReason()).isEqualTo("robots_html");
        assertThat(outcome.observed().bodyTruncated()).isTrue();
    }

    @Test
    void bodyOfExactlyTheLimitIsNotTruncated() throws InterruptedException {
        // GIVEN a robots.txt of exactly the read limit
        int limit = DefaultRobotsStepService.MAX_ROBOTS_TXT_BYTES;
        MockSite site = site().on(
                        "/robots.txt",
                        exchange -> MockSite.streamBytes(exchange, "text/plain", "User-agent: *\n", limit));

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN the whole body is kept and not marked truncated
        assertThat(outcome.observed().body()).hasSize(limit);
        assertThat(outcome.observed().bodyTruncated()).isFalse();
    }

    @Test
    void invalidUtf8IsReplaced() throws InterruptedException {
        // GIVEN a robots.txt with an invalid UTF-8 byte
        MockSite site = site().on("/robots.txt", exchange -> {
            byte[] bytes = {'U', 's', 'e', 'r', '-', 'a', 'g', 'e', 'n', 't', ':', ' ', (byte) 0xFF, '\n'};
            exchange.getResponseHeaders().add("Content-Type", "text/plain");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write(bytes);
            }
        });

        // WHEN the step runs
        RobotsStepOutcome outcome = service.run(site.rootUrl(), Optional.empty());

        // THEN the invalid byte is decoded as the replacement character
        assertThat(outcome.observed().body()).isEqualTo("User-agent: �\n");
    }

    private MockSite site() {
        MockSite site = MockSite.start();
        sites.add(site);
        return site;
    }

    private static String robotsUrl(MockSite site) {
        return site.rootUrl() + "robots.txt";
    }

    private static StoredRobots stored(String url, String body) {
        return new StoredRobots(1, url, 200, null, body, false, "hash", ETAG, LAST_MODIFIED, FETCHED_AT, FETCHED_AT);
    }

    private static void sleep(long millis) throws IOException {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IOException(e);
        }
    }
}
