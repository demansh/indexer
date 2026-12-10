package com.dem.indexer.discovery.config;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;
import org.springframework.util.unit.DataSize;

class SitemapFinderPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void hasDefaults() {
        // GIVEN no sitemap finder properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the defaults are used
            SitemapFinderProperties properties = context.getBean(SitemapFinderProperties.class);
            assertThat(properties.sitemapPaths())
                    .containsExactly(
                            "/sitemap.xml",
                            "/sitemap_index.xml",
                            "/sitemap-index.xml",
                            "/sitemap.xml.gz",
                            "/wp-sitemap.xml",
                            "/sitemap.txt");
            assertThat(properties.validationReadLimit()).isEqualTo(DataSize.ofKilobytes(64));
            assertThat(properties.maxCandidates()).isEqualTo(20);
        });
    }

    @Test
    void bindsValuesAlongsideDiscoveryProperties() {
        // GIVEN custom values under indexer.discovery
        // WHEN the context starts
        contextRunner
                .withPropertyValues(
                        "indexer.discovery.sitemap-paths=/a.xml,/b.txt",
                        "indexer.discovery.validation-read-limit=8KB",
                        "indexer.discovery.max-candidates=5",
                        "indexer.discovery.user-agent=bot/1")
                .run(context -> {
                    // THEN they are bound and the discovery properties still bind from the same prefix
                    SitemapFinderProperties properties = context.getBean(SitemapFinderProperties.class);
                    assertThat(properties.sitemapPaths()).containsExactly("/a.xml", "/b.txt");
                    assertThat(properties.validationReadLimitBytes()).isEqualTo(8 * 1024);
                    assertThat(properties.maxCandidates()).isEqualTo(5);
                    assertThat(context.getBean(DiscoveryProperties.class).userAgent())
                            .isEqualTo("bot/1");
                });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "indexer.discovery.sitemap-paths=sitemap.xml",
                "indexer.discovery.validation-read-limit=0B",
                "indexer.discovery.validation-read-limit=32MB",
                "indexer.discovery.max-candidates=0"
            })
    void rejectsInvalidValue(String property) {
        // GIVEN an invalid value
        String propertyName = property.substring(0, property.indexOf('='));

        // WHEN the context starts
        contextRunner.withPropertyValues(property).run(context -> {
            // THEN startup fails naming the property
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining(propertyName);
        });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties({SitemapFinderProperties.class, DiscoveryProperties.class})
    static class PropertiesConfiguration {}
}
