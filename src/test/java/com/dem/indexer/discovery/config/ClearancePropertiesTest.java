package com.dem.indexer.discovery.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class ClearancePropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void defaultsBatchSizeAndLeavesInputFileUnset() {
        // GIVEN no clearance properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the batch size defaults to 5000 and no input file is set
            ClearanceProperties properties = context.getBean(ClearanceProperties.class);
            assertThat(properties.loadBatchSize()).isEqualTo(5000);
            assertThat(properties.inputFile()).isNull();
        });
    }

    @Test
    void bindsInputFileAndBatchSize() {
        // GIVEN a classpath input file and a batch size
        // WHEN the context starts
        contextRunner
                .withPropertyValues(
                        "indexer.clearance.input-file=classpath:top-1m.txt", "indexer.clearance.load-batch-size=100")
                .run(context -> {
                    // THEN both are bound and the classpath resource resolves
                    ClearanceProperties properties = context.getBean(ClearanceProperties.class);
                    assertThat(properties.inputFile().exists()).isTrue();
                    assertThat(properties.inputFile().getFilename()).isEqualTo("top-1m.txt");
                    assertThat(properties.loadBatchSize()).isEqualTo(100);
                });
    }

    @Test
    void rejectsNonPositiveBatchSize() {
        // GIVEN a batch size of zero
        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.clearance.load-batch-size=0").run(context -> {
            // THEN startup fails naming the property
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .rootCause()
                    .hasMessageContaining("indexer.clearance.load-batch-size");
        });
    }

    @Test
    void defaultsHttpTimeoutsAndLeavesUserAgentUnset() {
        // GIVEN no clearance properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the timeouts have their defaults and the user agent stays unset
            ClearanceProperties properties = context.getBean(ClearanceProperties.class);
            assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(5));
            assertThat(properties.headersTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.bodyReadTimeout()).isEqualTo(Duration.ofSeconds(10));
            assertThat(properties.userAgent()).isNull();
        });
    }

    @Test
    void bindsHttpTimeoutsAndUserAgent() {
        // GIVEN custom timeouts and a user agent
        // WHEN the context starts
        contextRunner
                .withPropertyValues(
                        "indexer.clearance.connect-timeout=1s",
                        "indexer.clearance.headers-timeout=2s",
                        "indexer.clearance.body-read-timeout=3s",
                        "indexer.clearance.user-agent=indexer/1.0")
                .run(context -> {
                    // THEN all of them are bound
                    ClearanceProperties properties = context.getBean(ClearanceProperties.class);
                    assertThat(properties.connectTimeout()).isEqualTo(Duration.ofSeconds(1));
                    assertThat(properties.headersTimeout()).isEqualTo(Duration.ofSeconds(2));
                    assertThat(properties.bodyReadTimeout()).isEqualTo(Duration.ofSeconds(3));
                    assertThat(properties.userAgent()).isEqualTo("indexer/1.0");
                });
    }

    @ParameterizedTest
    @ValueSource(strings = {"connect-timeout", "headers-timeout", "body-read-timeout"})
    void rejectsNonPositiveTimeout(String propertyName) {
        // GIVEN a zero timeout
        // WHEN the context starts
        contextRunner
                .withPropertyValues("indexer.clearance." + propertyName + "=0s")
                .run(context -> {
                    // THEN startup fails naming the property
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("indexer.clearance." + propertyName);
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ClearanceProperties.class)
    static class PropertiesConfiguration {}
}
