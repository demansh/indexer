package com.dem.indexer;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.web.client.RestClient;

@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@Import(TestcontainersConfiguration.class)
class IndexerApplicationTest {

    @Value("${local.server.port}")
    private int port;

    @Test
    void healthEndpointsReportUp() {
        // GIVEN a running application
        RestClient client = RestClient.create("http://localhost:" + port);

        // WHEN health, liveness and readiness are requested
        // THEN each reports UP
        for (String path :
                new String[] {"/actuator/health", "/actuator/health/liveness", "/actuator/health/readiness"}) {
            String body = client.get().uri(path).retrieve().body(String.class);
            assertThat(body).as(path).contains("\"status\":\"UP\"");
        }
    }

    @Test
    void onlyHealthEndpointIsExposed() {
        // GIVEN a running application
        RestClient client = RestClient.create("http://localhost:" + port);

        // WHEN a non-health actuator endpoint is requested
        int status = client.get()
                .uri("/actuator/env")
                .exchange((request, response) -> response.getStatusCode().value());

        // THEN it is not found
        assertThat(status).isEqualTo(404);
    }

    @Test
    void startupFailsWithUnknownRole() {
        // GIVEN an unknown role
        SpringApplication application = new SpringApplication(IndexerApplication.class);

        // WHEN the application starts
        // THEN startup fails on binding indexer.role
        assertThatThrownBy(() -> application.run("--indexer.role=unknown", "--server.port=0"))
                .hasMessageContaining("indexer.role");
    }
}
