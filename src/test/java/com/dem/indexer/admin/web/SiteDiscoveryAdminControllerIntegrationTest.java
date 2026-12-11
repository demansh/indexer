package com.dem.indexer.admin.web;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.SiteRobotsRepository;
import com.dem.indexer.db.repo.SiteSitemapRepository;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.db.repo.model.FoundSitemap;
import com.dem.indexer.db.repo.model.SitemapKind;
import com.dem.indexer.db.repo.model.SitemapSource;
import com.dem.indexer.db.repo.model.StoredRobots;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class SiteDiscoveryAdminControllerIntegrationTest {

    private static final OffsetDateTime DISCOVERED_AT = OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC);
    private static final String ROBOTS_BODY = "User-agent: *\nDisallow:\n";

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private IndexPlanRepository indexPlanRepository;

    @Autowired
    private SiteRobotsRepository robotsRepository;

    @Autowired
    private SiteSitemapRepository sitemapRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private List<DueSite> sites;

    @BeforeEach
    void fillIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        indexPlanRepository.insertDomains(List.of("a.com", "b.com"));
        sites = indexPlanRepository.fetchDue(DISCOVERED_AT, DueCursor.START, 10);
        long id = sites.get(0).id();
        indexPlanRepository.saveDiscovery(
                id,
                DiscoveryResult.success("https://www.a.com/", "https://www.a.com/robots.txt"),
                DISCOVERED_AT,
                new DiscoverySchedule(DISCOVERED_AT.plusDays(30), 0));
        robotsRepository.upsert(new StoredRobots(
                id,
                "https://www.a.com/robots.txt",
                200,
                null,
                ROBOTS_BODY,
                false,
                "hash",
                "\"e1\"",
                null,
                DISCOVERED_AT,
                DISCOVERED_AT));
        sitemapRepository.upsert(
                id,
                List.of(
                        new FoundSitemap("https://www.a.com/sitemap.xml", SitemapSource.ROBOTS, SitemapKind.URLSET),
                        new FoundSitemap(
                                "https://cdn.a.com/index.xml", SitemapSource.ROBOTS, SitemapKind.SITEMAPINDEX)));
    }

    @Test
    void returnsSiteRobotsMetadataAndSitemaps() {
        // GIVEN a discovered site with a robots.txt row and two sitemaps
        long id = sites.get(0).id();

        // WHEN its discovery data is requested
        JsonNode body = getJson("/admin/index-plan/" + id + "/discovery");

        // THEN the row, the robots.txt metadata without its body and the sitemaps are returned
        assertThat(body.get("site").get("domain").asString()).isEqualTo("a.com");
        assertThat(body.get("site").get("discoveryStatus").asString()).isEqualTo("success");
        JsonNode robots = body.get("robots");
        assertThat(robots.get("url").asString()).isEqualTo("https://www.a.com/robots.txt");
        assertThat(robots.get("httpStatus").asInt()).isEqualTo(200);
        assertThat(robots.get("access").asString()).isEqualTo("RULES");
        assertThat(robots.get("bodyLength").asInt()).isEqualTo(ROBOTS_BODY.length());
        assertThat(robots.get("etag").asString()).isEqualTo("\"e1\"");
        assertThat(robots.has("body")).isFalse();
        assertThat(body.get("sitemaps")).hasSize(2);
        assertThat(body.get("sitemaps").get(0).get("url").asString()).isEqualTo("https://www.a.com/sitemap.xml");
        assertThat(body.get("sitemaps").get(1).get("kind").asString()).isEqualTo("SITEMAPINDEX");
    }

    @Test
    void siteWithoutDiscoveryDataHasNoRobotsAndNoSitemaps() {
        // GIVEN a pending site
        long id = sites.get(1).id();

        // WHEN its discovery data is requested
        JsonNode body = getJson("/admin/index-plan/" + id + "/discovery");

        // THEN robots is null and the sitemap list is empty
        assertThat(body.get("site").get("domain").asString()).isEqualTo("b.com");
        assertThat(body.get("robots").isNull()).isTrue();
        assertThat(body.get("sitemaps")).isEmpty();
    }

    @Test
    void unknownSiteGivesNotFound() {
        // GIVEN an id that is not in the index plan
        long unknownId = sites.get(1).id() + 1000;

        // WHEN its discovery data is requested
        Response response = get("/admin/index-plan/" + unknownId + "/discovery");

        // THEN it is not found
        assertThat(response.status()).isEqualTo(404);
        assertThat(response.body()).contains(String.valueOf(unknownId));
    }

    @Test
    void nonNumericIdGivesBadRequest() {
        // GIVEN a non-numeric id
        // WHEN its discovery data is requested
        Response response = get("/admin/index-plan/abc/discovery");

        // THEN it is rejected naming the parameter
        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains("id");
    }

    private Response get(String path) {
        return RestClient.create("http://localhost:" + port)
                .get()
                .uri(path)
                .exchange(
                        (request, result) -> new Response(result.getStatusCode().value(), result.bodyTo(String.class)));
    }

    private JsonNode getJson(String path) {
        String body = RestClient.create("http://localhost:" + port)
                .get()
                .uri(path)
                .retrieve()
                .body(String.class);
        return objectMapper.readTree(body);
    }

    private record Response(int status, String body) {}
}
