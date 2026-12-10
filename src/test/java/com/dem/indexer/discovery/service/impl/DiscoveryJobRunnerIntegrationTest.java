package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.TestcontainersConfiguration;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.web.client.RestClient;

@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "indexer.role=discovery",
            "indexer.discovery.enabled=true",
            "indexer.discovery.user-agent=indexer-test",
            "indexer.discovery.shutdown-grace-period=200ms"
        })
@Import({TestcontainersConfiguration.class, DiscoveryJobRunnerIntegrationTest.BlockingChecker.class})
class DiscoveryJobRunnerIntegrationTest {

    private static final CountDownLatch CHECK_STARTED = new CountDownLatch(1);
    private static final CountDownLatch RELEASE_CHECK = new CountDownLatch(1);
    private static final Path INPUT_FILE = createInputFile();

    @Value("${local.server.port}")
    private int port;

    @DynamicPropertySource
    static void inputFile(DynamicPropertyRegistry registry) {
        registry.add("indexer.discovery.input-file", () -> INPUT_FILE.toUri().toString());
    }

    @AfterAll
    static void releaseCheck() {
        RELEASE_CHECK.countDown();
    }

    @Test
    void jobStartsAfterStartupAndReadinessStaysUp() throws InterruptedException {
        // GIVEN an application with the discovery job enabled and a site check that blocks
        // WHEN the application is ready
        boolean started = CHECK_STARTED.await(30, TimeUnit.SECONDS);

        // THEN the job runs on its own thread and readiness reports UP while the check is in flight
        assertThat(started).isTrue();
        assertThat(RELEASE_CHECK.getCount()).isEqualTo(1);
        String body = RestClient.create("http://localhost:" + port)
                .get()
                .uri("/actuator/health/readiness")
                .retrieve()
                .body(String.class);
        assertThat(body).contains("\"status\":\"UP\"");
    }

    private static Path createInputFile() {
        try {
            Path file = Files.createTempFile("discovery-runner-", ".txt");
            file.toFile().deleteOnExit();
            return Files.write(file, List.of("blocked.test"));
        } catch (IOException e) {
            throw new IllegalStateException("Failed to create the discovery input file", e);
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class BlockingChecker {

        @Bean
        @Primary
        SiteCheckService blockingSiteCheckService() {
            return domain -> {
                CHECK_STARTED.countDown();
                RELEASE_CHECK.await();
                return DiscoveryResult.failed(null, null, "dns");
            };
        }
    }
}
