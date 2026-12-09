package com.dem.indexer.admin.web;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.IndexerApplication;
import com.dem.indexer.TestcontainersConfiguration;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.web.server.context.WebServerApplicationContext;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.web.client.RestClient;

class IndexPlanAdminRoleTest {

    @ParameterizedTest
    @ValueSource(strings = {"discovery", "worker"})
    void endpointIsNotAvailableOutsideApiRole(String role) {
        // GIVEN the application running in a non-api role
        SpringApplication application =
                new SpringApplication(IndexerApplication.class, TestcontainersConfiguration.class);
        try (ConfigurableApplicationContext context = application.run(
                "--indexer.role=" + role, "--indexer.clearance.user-agent=indexer-test", "--server.port=0")) {
            int port = ((WebServerApplicationContext) context).getWebServer().getPort();

            // WHEN the admin endpoint is requested
            int status = RestClient.create("http://localhost:" + port)
                    .get()
                    .uri("/admin/index-plan")
                    .exchange((request, response) -> response.getStatusCode().value());

            // THEN it is not found
            assertThat(status).isEqualTo(404);
        }
    }
}
