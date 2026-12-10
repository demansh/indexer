package com.dem.indexer.discovery.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class RobotsPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void defaultsMaxAgeTo24Hours() {
        // GIVEN no robots properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN max-age is 24 hours
            assertThat(context.getBean(RobotsProperties.class).maxAge()).isEqualTo(Duration.ofHours(24));
        });
    }

    @Test
    void bindsMaxAge() {
        // GIVEN a max-age of 6 hours
        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.robots.max-age=6h").run(context -> {
            // THEN it is bound
            assertThat(context.getBean(RobotsProperties.class).maxAge()).isEqualTo(Duration.ofHours(6));
        });
    }

    @Test
    void rejectsZeroMaxAge() {
        // GIVEN a max-age of zero
        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.robots.max-age=0s").run(context -> {
            // THEN it fails
            assertThat(context).hasFailed();
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(RobotsProperties.class)
    static class PropertiesConfiguration {}
}
