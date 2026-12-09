package com.dem.indexer.discovery.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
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

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(ClearanceProperties.class)
    static class PropertiesConfiguration {}
}
