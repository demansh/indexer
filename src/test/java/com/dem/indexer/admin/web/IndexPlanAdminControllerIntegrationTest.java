package com.dem.indexer.admin.web;

import static com.dem.indexer.db.Tables.INDEX_PLAN;
import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.stream.IntStream;
import org.jooq.DSLContext;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class IndexPlanAdminControllerIntegrationTest {

    private static final OffsetDateTime DISCOVERED_AT = OffsetDateTime.of(2026, 12, 9, 10, 0, 0, 0, ZoneOffset.UTC);

    @Value("${local.server.port}")
    private int port;

    @Autowired
    private DSLContext dsl;

    @Autowired
    private IndexPlanRepository repository;

    @Autowired
    private ObjectMapper objectMapper;

    private List<DueSite> sites;

    @BeforeEach
    void fillIndexPlan() {
        dsl.deleteFrom(INDEX_PLAN).execute();
        repository.insertDomains(List.of("a.com", "b.com", "c.com", "d.com", "e.com"));
        sites = repository.fetchDue(DISCOVERED_AT, DueCursor.START, 10);
        repository.saveDiscovery(
                sites.get(0).id(),
                DiscoveryResult.success("https://www.a.com/", "https://www.a.com/robots.txt"),
                DISCOVERED_AT,
                new DiscoverySchedule(DISCOVERED_AT.plusDays(30), 0));
        repository.saveDiscovery(
                sites.get(2).id(),
                DiscoveryResult.failed("https://c.com/", null, "robots_404"),
                DISCOVERED_AT,
                new DiscoverySchedule(DISCOVERED_AT.plusDays(7), 1));
    }

    @Test
    void firstPageHasRowsInIdOrderWithAllColumnsAndTotals() {
        // GIVEN five rows: one success, one failed, three pending
        // WHEN the first page of two is requested
        JsonNode body = getJson("/admin/index-plan?page=0&size=2");

        // THEN the first two rows are returned with every column, the real totals and a link to the next page
        assertTotals(body, 0, 2, 5, 3);
        assertThat(body.get("next").asString()).isEqualTo(baseUrl() + "/admin/index-plan?page=1&size=2");
        JsonNode items = body.get("items");
        assertThat(items).hasSize(2);

        JsonNode success = items.get(0);
        assertThat(success.get("id").asLong()).isEqualTo(sites.get(0).id());
        assertThat(success.get("domain").asString()).isEqualTo("a.com");
        assertThat(success.get("canonicalUrl").asString()).isEqualTo("https://www.a.com/");
        assertThat(success.get("robotsTxtUrl").asString()).isEqualTo("https://www.a.com/robots.txt");
        assertThat(success.get("discoveryStatus").asString()).isEqualTo("success");
        assertThat(success.get("discoveryError").isNull()).isTrue();
        assertThat(OffsetDateTime.parse(success.get("lastDiscoveryAt").asString()))
                .isEqualTo(DISCOVERED_AT);
        assertThat(OffsetDateTime.parse(success.get("nextDiscoveryAt").asString()))
                .isEqualTo(DISCOVERED_AT.plusDays(30));
        assertThat(success.get("discoveryFailures").asInt()).isZero();
        assertThat(OffsetDateTime.parse(success.get("createdAt").asString())).isNotNull();

        JsonNode pending = items.get(1);
        assertThat(pending.get("domain").asString()).isEqualTo("b.com");
        for (String field : List.of(
                "canonicalUrl",
                "robotsTxtUrl",
                "discoveryStatus",
                "discoveryError",
                "lastDiscoveryAt",
                "nextDiscoveryAt")) {
            assertThat(pending.has(field)).as(field).isTrue();
            assertThat(pending.get(field).isNull()).as(field).isTrue();
        }
    }

    @Test
    void middlePageReturnsNextRows() {
        // GIVEN five rows
        // WHEN the second page of two is requested
        JsonNode body = getJson("/admin/index-plan?page=1&size=2");

        // THEN the third and fourth rows are returned, the failed one with its reason
        assertTotals(body, 1, 2, 5, 3);
        assertThat(body.get("next").asString()).isEqualTo(baseUrl() + "/admin/index-plan?page=2&size=2");
        JsonNode items = body.get("items");
        assertThat(items).hasSize(2);
        assertThat(items.get(0).get("domain").asString()).isEqualTo("c.com");
        assertThat(items.get(0).get("discoveryStatus").asString()).isEqualTo("failed");
        assertThat(items.get(0).get("discoveryError").asString()).isEqualTo("robots_404");
        assertThat(items.get(0).get("robotsTxtUrl").isNull()).isTrue();
        assertThat(items.get(0).get("discoveryFailures").asInt()).isEqualTo(1);
        assertThat(items.get(1).get("domain").asString()).isEqualTo("d.com");
    }

    @Test
    void pagePastTheEndIsEmptyWithRealTotals() {
        // GIVEN five rows
        // WHEN a page past the end is requested
        JsonNode body = getJson("/admin/index-plan?page=7&size=2");

        // THEN the items are empty and the totals are real
        assertTotals(body, 7, 2, 5, 3);
        assertThat(body.get("items")).isEmpty();
        assertThat(body.get("next").isNull()).isTrue();
    }

    @Test
    void defaultsApplyWithoutParameters() {
        // GIVEN five rows
        // WHEN the endpoint is requested without page and size
        JsonNode body = getJson("/admin/index-plan");

        // THEN the first page of size 50 holds every row and has no next page
        assertTotals(body, 0, 50, 5, 1);
        assertThat(body.get("items")).hasSize(5);
        assertThat(body.has("next")).isTrue();
        assertThat(body.get("next").isNull()).isTrue();
    }

    @Test
    void maxPageSizeIsAccepted() {
        // GIVEN five rows
        // WHEN the maximum size is requested
        JsonNode body = getJson("/admin/index-plan?size=500");

        // THEN the request succeeds
        assertTotals(body, 0, 500, 5, 1);
    }

    @Test
    void lastPageHasNoNextLink() {
        // GIVEN five rows
        // WHEN the last page of two is requested
        JsonNode body = getJson("/admin/index-plan?page=2&size=2");

        // THEN it holds the fifth row and no next link
        assertTotals(body, 2, 2, 5, 3);
        assertThat(body.get("items")).hasSize(1);
        assertThat(body.get("next").isNull()).isTrue();
    }

    @Test
    void nextLinkCarriesDefaultSizeWhenSizeIsAbsent() {
        // GIVEN more rows than the default page size
        repository.insertDomains(
                IntStream.range(0, 50).mapToObj(i -> "extra" + i + ".com").toList());

        // WHEN the endpoint is requested without parameters
        JsonNode body = getJson("/admin/index-plan");

        // THEN the next link points to the second page with the default size
        assertThat(body.get("next").asString()).isEqualTo(baseUrl() + "/admin/index-plan?page=1&size=50");
    }

    @ParameterizedTest
    @ValueSource(strings = {"page=-1", "page=abc", "size=0", "size=501", "size=abc"})
    void invalidParameterGivesBadRequestNamingIt(String query) {
        // GIVEN an invalid page or size
        String parameter = query.substring(0, query.indexOf('='));

        // WHEN the endpoint is requested
        RestClient client = RestClient.create("http://localhost:" + port);
        Response response = client.get()
                .uri("/admin/index-plan?" + query)
                .exchange(
                        (request, result) -> new Response(result.getStatusCode().value(), result.bodyTo(String.class)));

        // THEN it is rejected with a message naming the parameter
        assertThat(response.status()).isEqualTo(400);
        assertThat(response.body()).contains(parameter);
    }

    private String baseUrl() {
        return "http://localhost:" + port;
    }

    private JsonNode getJson(String path) {
        String body = RestClient.create(baseUrl()).get().uri(path).retrieve().body(String.class);
        return objectMapper.readTree(body);
    }

    private static void assertTotals(JsonNode body, int page, int size, long totalItems, long totalPages) {
        assertThat(body.get("page").asInt()).isEqualTo(page);
        assertThat(body.get("size").asInt()).isEqualTo(size);
        assertThat(body.get("totalItems").asLong()).isEqualTo(totalItems);
        assertThat(body.get("totalPages").asLong()).isEqualTo(totalPages);
    }

    private record Response(int status, String body) {}
}
