package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoveryStatus;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.Homepage;
import com.dem.indexer.discovery.model.SiteCheckOutcome;
import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import java.io.IOException;
import java.io.OutputStream;
import java.net.ServerSocket;
import java.net.URI;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

class DefaultSiteCheckServiceTest {

    private static final String DOMAIN = "localhost";
    private static final String USER_AGENT = "indexer-test/1.0 (+https://example.org/bot)";
    private static final Duration SHORT_TIMEOUT = Duration.ofMillis(500);
    private static final long SLOW_MILLIS = 3_000;

    private final DiscoveryProperties properties = new DiscoveryProperties(
            null,
            1,
            Duration.ofSeconds(2),
            SHORT_TIMEOUT,
            SHORT_TIMEOUT,
            USER_AGENT,
            false,
            1,
            1,
            1,
            SHORT_TIMEOUT,
            1,
            Duration.ofDays(30),
            Duration.ofDays(1),
            Duration.ofDays(7),
            Duration.ofDays(90),
            6,
            0.1,
            Duration.ofMinutes(5),
            50);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(properties.connectTimeout())
            .build();
    private final List<MockSite> sites = new ArrayList<>();

    @AfterEach
    void tearDown() {
        sites.forEach(MockSite::close);
        httpClient.shutdownNow();
    }

    @Test
    void firstSuccessfulCandidateWins() throws InterruptedException {
        // GIVEN four healthy candidates
        List<MockSite> candidates = List.of(site().healthy(), site().healthy(), site().healthy(), site().healthy());

        // WHEN the site is checked
        DiscoveryResult result = checkWith(candidates);

        // THEN the first candidate is canonical and the others are never requested
        assertThat(result)
                .isEqualTo(DiscoveryResult.success(
                        candidates.get(0).rootUrl(), candidates.get(0).rootUrl() + "robots.txt"));
        assertThat(candidates.subList(1, 4))
                .allSatisfy(site -> assertThat(site.requests()).isEmpty());
    }

    @Test
    void triesCandidatesInOrderUntilOneSucceeds() throws InterruptedException {
        // GIVEN a refused first candidate, a 503 second, a healthy third and a healthy fourth
        MockSite unavailable = site().on("/", exchange -> MockSite.respond(exchange, 503, "text/plain", "down"));
        MockSite healthy = site().healthy();
        MockSite unused = site().healthy();

        // WHEN the site is checked
        DiscoveryResult result = checker(domain ->
                        List.of(refusedUri(), unavailable.root(DOMAIN), healthy.root(DOMAIN), unused.root(DOMAIN)))
                .check(DOMAIN);

        // THEN the third candidate is canonical, the second was tried and the fourth was not
        assertThat(result.status()).isEqualTo(DiscoveryStatus.SUCCESS);
        assertThat(result.canonicalUrl()).isEqualTo(healthy.rootUrl());
        assertThat(unavailable.requests()).extracting(MockSite.Request::path).containsExactly("/");
        assertThat(unused.requests()).isEmpty();
    }

    @Test
    void sendsConfiguredUserAgent() throws InterruptedException {
        // GIVEN a healthy site
        MockSite site = site().healthy();

        // WHEN the site is checked
        checkWith(List.of(site));

        // THEN every request carries the configured user agent
        assertThat(site.requests())
                .hasSize(2)
                .allSatisfy(request -> assertThat(request.userAgent()).isEqualTo(USER_AGENT));
    }

    @Test
    void followsRelativeRedirectsToCanonicalUrl() throws InterruptedException {
        // GIVEN a homepage that redirects through relative locations
        MockSite site = site().redirect("/", 301, "/start/")
                .redirect("/start/", 302, "next")
                .html("/start/next")
                .robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the canonical URL is the root of the final URL
        assertThat(result).isEqualTo(DiscoveryResult.success(site.rootUrl(), site.rootUrl() + "robots.txt"));
        assertThat(site.requests()).extracting(MockSite.Request::path).startsWith("/", "/start/", "/start/next");
    }

    @Test
    void followsUpToFiveRedirects() throws InterruptedException {
        // GIVEN a chain of exactly five redirects
        MockSite site = redirectChain(site(), 5).robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check succeeds
        assertThat(result.status()).isEqualTo(DiscoveryStatus.SUCCESS);
    }

    @Test
    void failsOnMoreThanFiveRedirects() throws InterruptedException {
        // GIVEN a chain of six redirects
        MockSite site = redirectChain(site(), 6).robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with too many redirects
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "too_many_redirects"));
    }

    @Test
    void failsOnRedirectLoop() throws InterruptedException {
        // GIVEN two pages that redirect to each other
        MockSite site = site().redirect("/", 302, "/loop").redirect("/loop", 302, "/");

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the loop ends as too many redirects
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "too_many_redirects"));
    }

    @Test
    void failsOnRedirectWithoutLocation() throws InterruptedException {
        // GIVEN a homepage that answers 302 without a Location header
        MockSite site = site().on("/", exchange -> {
            exchange.sendResponseHeaders(302, -1);
            exchange.close();
        });

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with a bad redirect
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "bad_redirect"));
    }

    @Test
    void failsOnRedirectToUnsupportedScheme() throws InterruptedException {
        // GIVEN a homepage that redirects to an ftp URL
        MockSite site = site().redirect("/", 302, "ftp://localhost/");

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with a bad redirect
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "bad_redirect"));
    }

    @Test
    void failsWhenChainEndsOnForeignHost() throws InterruptedException {
        // GIVEN a homepage that redirects to the same server under another host name
        MockSite site = site().html("/elsewhere").robotsTxt();
        site.redirect("/", 302, site.root("127.0.0.1") + "elsewhere");

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with a foreign host
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "foreign_host"));
    }

    @Test
    void acceptsIntermediateHopOnForeignHost() throws InterruptedException {
        // GIVEN a homepage that redirects through another host and back
        MockSite site = site().html("/home").robotsTxt();
        site.redirect("/", 302, site.root("127.0.0.1") + "hop").redirect("/hop", 302, site.root(DOMAIN) + "home");

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check succeeds on the original host
        assertThat(result.status()).isEqualTo(DiscoveryStatus.SUCCESS);
        assertThat(result.canonicalUrl()).isEqualTo(site.rootUrl());
    }

    @Test
    void failsOnNonHtmlHomepage() throws InterruptedException {
        // GIVEN a homepage served as JSON
        MockSite site = site().on("/", exchange -> MockSite.respond(exchange, 200, "application/json", "{}"))
                .robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with not html
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "not_html"));
    }

    @Test
    void acceptsHtmlMediaTypeWithParameters() throws InterruptedException {
        // GIVEN a homepage served as text/html with a charset
        MockSite site = site().on(
                        "/", exchange -> MockSite.respond(exchange, 200, "Text/HTML; charset=utf-8", "<html></html>"))
                .robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check succeeds
        assertThat(result.status()).isEqualTo(DiscoveryStatus.SUCCESS);
    }

    @Test
    void recordsFurthestErrorWhenAllCandidatesFail() throws InterruptedException {
        // GIVEN candidates failing with connect, http_404, not_html and http_500
        MockSite notFound = site();
        MockSite json = site().on("/", exchange -> MockSite.respond(exchange, 200, "application/json", "{}"));
        MockSite broken = site().on("/", exchange -> MockSite.respond(exchange, 500, "text/plain", "oops"));

        // WHEN the site is checked
        DiscoveryResult result = checker(
                        domain -> List.of(refusedUri(), notFound.root(DOMAIN), json.root(DOMAIN), broken.root(DOMAIN)))
                .check(DOMAIN);

        // THEN the error of the candidate that got furthest is recorded
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "not_html"));
    }

    @Test
    void furthestErrorTieGoesToEarlierCandidate() throws InterruptedException {
        // GIVEN candidates failing with connect, http_404, http_503 and connect
        MockSite notFound = site();
        MockSite unavailable = site().on("/", exchange -> MockSite.respond(exchange, 503, "text/plain", "down"));

        // WHEN the site is checked
        DiscoveryResult result = checker(
                        domain -> List.of(refusedUri(), notFound.root(DOMAIN), unavailable.root(DOMAIN), refusedUri()))
                .check(DOMAIN);

        // THEN the earlier of the two http errors is recorded
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "http_404"));
    }

    @Test
    void recordsConnectErrorForRefusedConnection() throws InterruptedException {
        // GIVEN a single candidate on a closed port
        // WHEN the site is checked
        DiscoveryResult result = checker(domain -> List.of(refusedUri())).check(DOMAIN);

        // THEN the check fails with connect
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "connect"));
    }

    @Test
    void robotsTxtNotFoundKeepsCanonicalUrl() throws InterruptedException {
        // GIVEN a homepage without robots.txt
        MockSite site = site().html("/");

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with robots_http_404 and keeps the canonical URL
        assertThat(result).isEqualTo(DiscoveryResult.failed(site.rootUrl(), null, "robots_http_404"));
    }

    @Test
    void rejectsHtmlStubServedAsPlainText() throws InterruptedException {
        // GIVEN a robots.txt that is an HTML page served as text/plain
        MockSite site = site().html("/")
                .on(
                        "/robots.txt",
                        exchange -> MockSite.respond(
                                exchange, 200, "text/plain", "\n  <!DOCTYPE HTML><html><body>Not found</body></html>"));

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with robots_html and keeps the canonical URL
        assertThat(result).isEqualTo(DiscoveryResult.failed(site.rootUrl(), null, "robots_html"));
    }

    @Test
    void rejectsRobotsTxtWithHtmlMediaType() throws InterruptedException {
        // GIVEN a robots.txt served as text/html
        MockSite site = site().html("/")
                .on("/robots.txt", exchange -> MockSite.respond(exchange, 200, "text/html", "User-agent: *"));

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with robots_html
        assertThat(result).isEqualTo(DiscoveryResult.failed(site.rootUrl(), null, "robots_html"));
    }

    @Test
    void savesFinalRobotsTxtUrlAfterRedirect() throws InterruptedException {
        // GIVEN a robots.txt that redirects to another path
        MockSite site = site().html("/")
                .redirect("/robots.txt", 301, "/static/robots.txt")
                .on("/static/robots.txt", exchange -> MockSite.respond(exchange, 200, "text/plain", "User-agent: *"));

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the final robots.txt URL is recorded
        assertThat(result).isEqualTo(DiscoveryResult.success(site.rootUrl(), site.rootUrl() + "static/robots.txt"));
    }

    @Test
    void timesOutBeforeHeaders() throws InterruptedException {
        // GIVEN a homepage that delays its response headers past the timeout
        MockSite site = site().on("/", exchange -> {
            sleep(SLOW_MILLIS);
            MockSite.respond(exchange, 200, "text/html", "<html></html>");
        });

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with timeout
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "timeout"));
    }

    @Test
    void timesOutOnSlowBody() throws InterruptedException {
        // GIVEN a homepage that sends headers at once and the body past the deadline
        MockSite site = site().on("/", exchange -> {
            exchange.getResponseHeaders().add("Content-Type", "text/html");
            exchange.sendResponseHeaders(200, 0);
            try (OutputStream out = exchange.getResponseBody()) {
                out.write("<html>".getBytes(StandardCharsets.UTF_8));
                out.flush();
                sleep(SLOW_MILLIS);
                out.write("</html>".getBytes(StandardCharsets.UTF_8));
            }
        });

        // WHEN the site is checked
        long startedAt = System.nanoTime();
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with timeout well before the body would finish
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "timeout"));
        assertThat(Duration.ofNanos(System.nanoTime() - startedAt)).isLessThan(Duration.ofMillis(SLOW_MILLIS));
    }

    @Test
    void acceptsHomepageOfExactlyOneMegabyte() throws InterruptedException {
        // GIVEN a homepage of exactly 1 MB
        MockSite site = site().on(
                        "/",
                        exchange ->
                                MockSite.streamBytes(exchange, "text/html", DefaultSiteCheckService.MAX_HOMEPAGE_BYTES))
                .robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check succeeds
        assertThat(result.status()).isEqualTo(DiscoveryStatus.SUCCESS);
    }

    @Test
    void acceptsHomepageOverOneMegabyte() throws InterruptedException {
        // GIVEN an HTML homepage far over 1 MB and a valid robots.txt
        MockSite site = site().on(
                        "/",
                        exchange -> MockSite.streamBytes(
                                exchange, "text/html", 20 * DefaultSiteCheckService.MAX_HOMEPAGE_BYTES))
                .robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check succeeds
        assertThat(result).isEqualTo(DiscoveryResult.success(site.rootUrl(), site.rootUrl() + "robots.txt"));
    }

    @Test
    void acceptsRobotsTxtOver512Kilobytes() throws InterruptedException {
        // GIVEN a plain text robots.txt far over 512 KB
        MockSite site = site().html("/")
                .on(
                        "/robots.txt",
                        exchange -> MockSite.streamBytes(
                                exchange, "text/plain", 20 * DefaultRobotsStepService.MAX_ROBOTS_TXT_BYTES));

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check succeeds
        assertThat(result).isEqualTo(DiscoveryResult.success(site.rootUrl(), site.rootUrl() + "robots.txt"));
    }

    @Test
    void rejectsHtmlRobotsTxtOver512Kilobytes() throws InterruptedException {
        // GIVEN an HTML page over 512 KB served as text/plain robots.txt
        MockSite site = site().html("/")
                .on(
                        "/robots.txt",
                        exchange -> MockSite.streamBytes(
                                exchange,
                                "text/plain",
                                "<!doctype html>",
                                2 * DefaultRobotsStepService.MAX_ROBOTS_TXT_BYTES));

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with robots_html and keeps the canonical URL
        assertThat(result).isEqualTo(DiscoveryResult.failed(site.rootUrl(), null, "robots_html"));
    }

    @Test
    void failsOnHomepageBodyCutOff() throws InterruptedException {
        // GIVEN a homepage that announces a longer body than it sends and closes the connection
        MockSite site = site().on("/", exchange -> {
                    exchange.getResponseHeaders().add("Content-Type", "text/html");
                    exchange.sendResponseHeaders(200, 10_000);
                    OutputStream out = exchange.getResponseBody();
                    out.write("<html>".getBytes(StandardCharsets.UTF_8));
                    out.flush();
                    exchange.close();
                })
                .robotsTxt();

        // WHEN the site is checked
        DiscoveryResult result = checkWith(List.of(site));

        // THEN the check fails with a connection error
        assertThat(result).isEqualTo(DiscoveryResult.failed(null, null, "connect"));
    }

    @Test
    void inspectReturnsHomepageFinalUrlAndBytes() throws InterruptedException {
        // GIVEN a homepage behind a redirect and a valid robots.txt
        MockSite site = site().redirect("/", 301, "/home")
                .on("/home", exchange -> MockSite.respond(exchange, 200, "text/html", "<html>home</html>"))
                .robotsTxt();

        // WHEN the site is inspected
        SiteCheckOutcome outcome = checker(domain -> List.of(site.root(DOMAIN))).inspect(DOMAIN);

        // THEN the homepage final URL and bytes come with the result
        assertThat(outcome.result()).isEqualTo(DiscoveryResult.success(site.rootUrl(), site.rootUrl() + "robots.txt"));
        assertThat(outcome.homepage())
                .contains(new Homepage(site.rootUrl() + "home", "<html>home</html>".getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void inspectKeepsHomepageWhenRobotsTxtFails() throws InterruptedException {
        // GIVEN a homepage without robots.txt
        MockSite site = site().html("/");

        // WHEN the site is inspected
        SiteCheckOutcome outcome = checkWithOutcome(site);

        // THEN the robots failure keeps the homepage
        assertThat(outcome.result().error()).isEqualTo("robots_http_404");
        assertThat(outcome.homepage()).map(Homepage::finalUrl).contains(site.rootUrl());
    }

    @Test
    void inspectHasNoHomepageWhenNoCandidatePasses() throws InterruptedException {
        // GIVEN a single refused candidate
        // WHEN the site is inspected
        SiteCheckOutcome outcome = checker(domain -> List.of(refusedUri())).inspect(DOMAIN);

        // THEN there is no homepage
        assertThat(outcome.result().error()).isEqualTo("connect");
        assertThat(outcome.homepage()).isEmpty();
    }

    @Test
    void requiresUserAgent() {
        // GIVEN properties without a user agent
        DiscoveryProperties withoutUserAgent = new DiscoveryProperties(
                null,
                1,
                SHORT_TIMEOUT,
                SHORT_TIMEOUT,
                SHORT_TIMEOUT,
                " ",
                false,
                1,
                1,
                1,
                SHORT_TIMEOUT,
                1,
                Duration.ofDays(30),
                Duration.ofDays(1),
                Duration.ofDays(7),
                Duration.ofDays(90),
                6,
                0.1,
                Duration.ofMinutes(5),
                50);

        // WHEN the checker is created
        // THEN creation fails naming the property
        assertThatThrownBy(() -> new DefaultSiteCheckService(
                        httpClient,
                        domain -> List.of(),
                        (canonicalRoot, stored) -> {
                            throw new AssertionError("not called");
                        },
                        withoutUserAgent))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("indexer.discovery.user-agent");
    }

    private MockSite site() {
        MockSite site = MockSite.start();
        sites.add(site);
        return site;
    }

    private DiscoveryResult checkWith(List<MockSite> candidates) throws InterruptedException {
        return checker(domain ->
                        candidates.stream().map(site -> site.root(DOMAIN)).toList())
                .check(DOMAIN);
    }

    private SiteCheckOutcome checkWithOutcome(MockSite site) throws InterruptedException {
        return checker(domain -> List.of(site.root(DOMAIN))).inspect(DOMAIN);
    }

    private DefaultSiteCheckService checker(CandidateUrlStrategy strategy) {
        DefaultRobotsStepService robotsStepService =
                new DefaultRobotsStepService(httpClient, new DefaultRobotsRulesService(properties), properties);
        return new DefaultSiteCheckService(httpClient, strategy, robotsStepService, properties);
    }

    private static MockSite redirectChain(MockSite site, int redirects) {
        for (int i = 0; i < redirects; i++) {
            site.redirect(i == 0 ? "/" : "/hop" + i, 302, "/hop" + (i + 1));
        }
        return site.html("/hop" + redirects);
    }

    private static URI refusedUri() {
        try (ServerSocket socket = new ServerSocket(0)) {
            return URI.create("http://" + DOMAIN + ":" + socket.getLocalPort() + "/");
        } catch (IOException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void sleep(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
