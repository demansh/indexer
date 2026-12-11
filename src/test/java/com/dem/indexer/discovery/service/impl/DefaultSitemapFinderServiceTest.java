package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.config.SitemapFinderProperties;
import com.dem.indexer.discovery.model.Homepage;
import com.dem.indexer.discovery.model.RobotsRules;
import com.dem.indexer.discovery.model.SitemapFinderResult;
import com.dem.indexer.discovery.model.SitemapRejection;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.http.HttpClient;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.zip.GZIPOutputStream;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.util.unit.DataSize;

class DefaultSitemapFinderServiceTest {

    private static final String USER_AGENT = "indexer-bot/1.0 (+https://example.org/bot)";
    private static final String URLSET = """
            <?xml version="1.0" encoding="UTF-8"?>
            <urlset xmlns="http://www.sitemaps.org/schemas/sitemap/0.9"><url><loc>https://a.test/</loc></url></urlset>
            """;
    private static final String SITEMAP_INDEX = """
            <sitemapindex xmlns="http://www.sitemaps.org/schemas/sitemap/0.9">
              <sitemap><loc>https://a.test/s1.xml</loc></sitemap>
            </sitemapindex>
            """;
    private static final String RSS = "<?xml version=\"1.0\"?><rss version=\"2.0\"><channel></channel></rss>";
    private static final String ATOM = "<feed xmlns=\"http://www.w3.org/2005/Atom\"><title>t</title></feed>";
    private static final List<String> DEFAULT_PATHS = List.of(
            "/sitemap.xml",
            "/sitemap_index.xml",
            "/sitemap-index.xml",
            "/sitemap.xml.gz",
            "/wp-sitemap.xml",
            "/sitemap.txt");

    private final DiscoveryProperties discoveryProperties = DefaultRobotsRulesServiceTest.properties(USER_AGENT, 50);
    private final DefaultRobotsRulesService rulesService = new DefaultRobotsRulesService(discoveryProperties);
    private final HttpClient httpClient = HttpClient.newBuilder()
            .version(HttpClient.Version.HTTP_1_1)
            .followRedirects(HttpClient.Redirect.NEVER)
            .connectTimeout(discoveryProperties.connectTimeout())
            .build();
    private final List<MockSite> sites = new ArrayList<>();

    @AfterEach
    void tearDown() {
        sites.forEach(MockSite::close);
        httpClient.shutdownNow();
    }

    @Test
    void validRobotsSitemapStopsTheSearch() throws InterruptedException {
        // GIVEN a robots.txt Sitemap line to a valid urlset and a homepage that links another sitemap
        MockSite site = site().on("/main.xml", xml(URLSET)).on("/sitemap.xml", xml(URLSET));
        RobotsRules rules = rules(site, "Sitemap: /main.xml\n");
        Homepage homepage = homepage(site, "<link rel=\"sitemap\" href=\"/linked.xml\">");

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules, Optional.of(homepage));

        // THEN only the robots sitemap is requested and found
        assertThat(result.sitemaps())
                .containsExactly(new FoundSitemap(url(site, "/main.xml"), SitemapSource.ROBOTS, SitemapKind.URLSET));
        assertThat(paths(site)).containsExactly("/main.xml");
    }

    @Test
    void homepageLinkIsFoundWithoutNewHomepageRequest() throws InterruptedException {
        // GIVEN a robots.txt without Sitemap lines and homepage bytes with a sitemap link
        MockSite site = site().on("/linked.xml", xml(URLSET));
        Homepage homepage = homepage(site, "<link rel=\"Sitemap\" type=\"application/xml\" href=\"linked.xml\">");

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules(site, ""), Optional.of(homepage));

        // THEN the linked sitemap is found and the homepage is not requested again
        assertThat(result.sitemaps())
                .containsExactly(new FoundSitemap(url(site, "/linked.xml"), SitemapSource.HTML, SitemapKind.URLSET));
        assertThat(paths(site)).containsExactly("/linked.xml");
    }

    @Test
    void guessedHtmlStubIsRejected() throws InterruptedException {
        // GIVEN a site answering /sitemap.xml with an HTML page and other guessed paths with 404
        MockSite site = site().html("/sitemap.xml");

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules(site, ""), Optional.empty());

        // THEN nothing is found and every guessed path is counted as not a sitemap
        assertThat(result.sitemaps()).isEmpty();
        assertThat(result.rejected(SitemapRejection.NOT_SITEMAP)).isEqualTo(DEFAULT_PATHS.size());
        assertThat(paths(site)).containsExactlyElementsOf(DEFAULT_PATHS);
    }

    @Test
    void disallowedGuessedPathIsNotRequested() throws InterruptedException {
        // GIVEN a robots.txt disallowing /sitemap.xml and a valid sitemap index at the next guessed path
        MockSite site = site().on("/sitemap.xml", xml(URLSET)).on("/sitemap_index.xml", xml(SITEMAP_INDEX));
        RobotsRules rules = rules(site, "User-agent: *\nDisallow: /sitemap.xml\n");

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules, Optional.empty());

        // THEN the disallowed path is skipped and counted, and the search stops at the first valid guess
        assertThat(result.sitemaps())
                .containsExactly(new FoundSitemap(
                        url(site, "/sitemap_index.xml"), SitemapSource.GUESSED, SitemapKind.SITEMAPINDEX));
        assertThat(result.rejected(SitemapRejection.DISALLOWED)).isEqualTo(1);
        assertThat(paths(site)).containsExactly("/sitemap_index.xml");
    }

    @Test
    void detectsGzipIndexAndTextAndRejectsFeeds() throws InterruptedException {
        // GIVEN robots.txt Sitemap lines to a gzip urlset with a neutral name, an index, a text list and two feeds
        MockSite site = site().on(
                        "/a.bin", exchange -> respondBytes(exchange, "application/octet-stream", gzip(URLSET)))
                .on("/index.xml", xml(SITEMAP_INDEX))
                .on(
                        "/list.txt",
                        exchange -> MockSite.respond(
                                exchange, 200, "text/plain", "\n\nhttps://a.test/one\nhttps://a.test/two\n"))
                .on("/rss.xml", xml(RSS))
                .on("/atom.xml", xml(ATOM));
        RobotsRules rules = rules(
                site,
                "Sitemap: /a.bin\nSitemap: /index.xml\nSitemap: /list.txt\nSitemap: /rss.xml\nSitemap: /atom.xml\n");

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules, Optional.empty());

        // THEN each real sitemap gets its kind and the feeds are rejected
        assertThat(result.sitemaps())
                .containsExactly(
                        new FoundSitemap(url(site, "/a.bin"), SitemapSource.ROBOTS, SitemapKind.URLSET),
                        new FoundSitemap(url(site, "/index.xml"), SitemapSource.ROBOTS, SitemapKind.SITEMAPINDEX),
                        new FoundSitemap(url(site, "/list.txt"), SitemapSource.ROBOTS, SitemapKind.TEXT));
        assertThat(result.rejected(SitemapRejection.NOT_SITEMAP)).isEqualTo(2);
    }

    @Test
    void robotsSitemapOnAnotherHostIsAccepted() throws InterruptedException {
        // GIVEN a robots.txt Sitemap line to the same server under another host name
        MockSite site = site().on("/cross.xml", xml(URLSET));
        String crossHostUrl = site.root("127.0.0.1") + "cross.xml";
        RobotsRules rules = rules(site, "Sitemap: " + crossHostUrl + "\n");

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules, Optional.empty());

        // THEN the cross-host sitemap is accepted
        assertThat(result.sitemaps())
                .containsExactly(new FoundSitemap(crossHostUrl, SitemapSource.ROBOTS, SitemapKind.URLSET));
    }

    @Test
    void htmlAndGuessedCandidatesOffTheSiteHostAreRejected() throws InterruptedException {
        // GIVEN homepage links to another host and a subdomain, and a guessed path redirecting to another host
        MockSite site = site().on("/elsewhere.xml", xml(URLSET));
        site.redirect("/sitemap.xml", 302, site.root("127.0.0.1") + "elsewhere.xml");
        Homepage homepage = homepage(
                site,
                "<link rel=\"sitemap\" href=\"" + site.root("127.0.0.1") + "elsewhere.xml\">"
                        + "<link rel=\"sitemap\" href=\"http://sub.localhost:" + site.port() + "/sitemap.xml\">");

        // WHEN sitemaps are searched with a single guessed path
        SitemapFinderResult result =
                finder(List.of("/sitemap.xml"), 20).find(site.rootUrl(), rules(site, ""), Optional.of(homepage));

        // THEN nothing is found; HTML candidates are rejected before a request, the redirect on its final host
        assertThat(result.sitemaps()).isEmpty();
        assertThat(result.rejected(SitemapRejection.FOREIGN_HOST)).isEqualTo(2);
        assertThat(result.rejected(SitemapRejection.SUBDOMAIN)).isEqualTo(1);
        assertThat(paths(site)).containsExactly("/sitemap.xml", "/elsewhere.xml");
    }

    @Test
    void storesFinalUrlAfterRedirect() throws InterruptedException {
        // GIVEN a guessed path redirecting to a sitemap on the site host
        MockSite site =
                site().redirect("/sitemap.xml", 301, "/static/sitemap.xml").on("/static/sitemap.xml", xml(URLSET));

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules(site, ""), Optional.empty());

        // THEN the final URL is stored
        assertThat(result.sitemaps())
                .containsExactly(
                        new FoundSitemap(url(site, "/static/sitemap.xml"), SitemapSource.GUESSED, SitemapKind.URLSET));
    }

    @Test
    void nothingValidGivesEmptyList() throws InterruptedException {
        // GIVEN a site without any sitemap
        MockSite site = site();

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder().find(site.rootUrl(), rules(site, ""), Optional.empty());

        // THEN the list is empty
        assertThat(result.sitemaps()).isEmpty();
    }

    @Test
    void validatesAtMostMaxCandidates() throws InterruptedException {
        // GIVEN a limit of 3 candidates and five broken robots.txt Sitemap lines
        MockSite site = site();
        String body = IntStream.rangeClosed(1, 5)
                .mapToObj(i -> "Sitemap: /missing" + i + ".xml")
                .collect(Collectors.joining("\n"));

        // WHEN sitemaps are searched
        SitemapFinderResult result = finder(DEFAULT_PATHS, 3).find(site.rootUrl(), rules(site, body), Optional.empty());

        // THEN only three requests are made
        assertThat(result.sitemaps()).isEmpty();
        assertThat(site.requests()).hasSize(3);
    }

    private DefaultSitemapFinderService finder() {
        return finder(DEFAULT_PATHS, 20);
    }

    private DefaultSitemapFinderService finder(List<String> paths, int maxCandidates) {
        return new DefaultSitemapFinderService(
                httpClient,
                discoveryProperties,
                new SitemapFinderProperties(paths, DataSize.ofKilobytes(64), maxCandidates));
    }

    private RobotsRules rules(MockSite site, String body) {
        return rulesService.parse(site.rootUrl() + "robots.txt", body);
    }

    private MockSite site() {
        MockSite site = MockSite.start();
        sites.add(site);
        return site;
    }

    private static Homepage homepage(MockSite site, String head) {
        String html = "<!doctype html><html><head>" + head + "</head><body>hi</body></html>";
        return new Homepage(site.rootUrl(), html.getBytes(StandardCharsets.UTF_8));
    }

    private static String url(MockSite site, String path) {
        return site.rootUrl() + path.substring(1);
    }

    private static List<String> paths(MockSite site) {
        return site.requests().stream().map(MockSite.Request::path).toList();
    }

    private static HttpHandler xml(String body) {
        return exchange -> MockSite.respond(exchange, 200, "application/xml", body);
    }

    private static void respondBytes(HttpExchange exchange, String contentType, byte[] bytes) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(200, bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    static byte[] gzip(String text) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        try (GZIPOutputStream out = new GZIPOutputStream(bytes)) {
            out.write(text.getBytes(StandardCharsets.UTF_8));
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
        return bytes.toByteArray();
    }
}
