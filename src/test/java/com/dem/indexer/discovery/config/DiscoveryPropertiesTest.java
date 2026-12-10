package com.dem.indexer.discovery.config;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Duration;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Configuration;

class DiscoveryPropertiesTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(PropertiesConfiguration.class);

    @Test
    void defaultsBatchSizeAndLeavesInputFileUnset() {
        // GIVEN no discovery properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the batch size defaults to 5000 and no input file is set
            DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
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
                        "indexer.discovery.input-file=classpath:top-1m.txt", "indexer.discovery.load-batch-size=100")
                .run(context -> {
                    // THEN both are bound and the classpath resource resolves
                    DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
                    assertThat(properties.inputFile().exists()).isTrue();
                    assertThat(properties.inputFile().getFilename()).isEqualTo("top-1m.txt");
                    assertThat(properties.loadBatchSize()).isEqualTo(100);
                });
    }

    @Test
    void rejectsNonPositiveBatchSize() {
        // GIVEN a batch size of zero
        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.discovery.load-batch-size=0").run(context -> {
            // THEN startup fails naming the property
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .rootCause()
                    .hasMessageContaining("indexer.discovery.load-batch-size");
        });
    }

    @Test
    void defaultsHttpTimeoutsAndLeavesUserAgentUnset() {
        // GIVEN no discovery properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the timeouts have their defaults and the user agent stays unset
            DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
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
                        "indexer.discovery.connect-timeout=1s",
                        "indexer.discovery.headers-timeout=2s",
                        "indexer.discovery.body-read-timeout=3s",
                        "indexer.discovery.user-agent=indexer/1.0")
                .run(context -> {
                    // THEN all of them are bound
                    DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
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
                .withPropertyValues("indexer.discovery." + propertyName + "=0s")
                .run(context -> {
                    // THEN startup fails naming the property
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("indexer.discovery." + propertyName);
                });
    }

    @Test
    void defaultsJobSettings() {
        // GIVEN no discovery properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the job is disabled and its settings have their defaults
            DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
            assertThat(properties.enabled()).isFalse();
            assertThat(properties.fetchBatchSize()).isEqualTo(1000);
            assertThat(properties.concurrency()).isEqualTo(200);
            assertThat(properties.progressLogEvery()).isEqualTo(1000);
            assertThat(properties.shutdownGracePeriod()).isEqualTo(Duration.ofSeconds(20));
            assertThat(properties.maxConsecutiveDbErrors()).isEqualTo(10);
        });
    }

    @Test
    void bindsJobSettings() {
        // GIVEN custom job settings
        // WHEN the context starts
        contextRunner
                .withPropertyValues(
                        "indexer.discovery.enabled=true",
                        "indexer.discovery.fetch-batch-size=10",
                        "indexer.discovery.concurrency=5",
                        "indexer.discovery.progress-log-every=50",
                        "indexer.discovery.shutdown-grace-period=3s",
                        "indexer.discovery.max-consecutive-db-errors=2")
                .run(context -> {
                    // THEN all of them are bound
                    DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
                    assertThat(properties.enabled()).isTrue();
                    assertThat(properties.fetchBatchSize()).isEqualTo(10);
                    assertThat(properties.concurrency()).isEqualTo(5);
                    assertThat(properties.progressLogEvery()).isEqualTo(50);
                    assertThat(properties.shutdownGracePeriod()).isEqualTo(Duration.ofSeconds(3));
                    assertThat(properties.maxConsecutiveDbErrors()).isEqualTo(2);
                });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "fetch-batch-size=0",
                "concurrency=0",
                "progress-log-every=0",
                "shutdown-grace-period=0s",
                "max-consecutive-db-errors=0",
                "max-robots-sitemaps=0"
            })
    void rejectsNonPositiveJobSetting(String property) {
        // GIVEN a job setting of zero
        String propertyName = "indexer.discovery." + property.substring(0, property.indexOf('='));

        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.discovery." + property).run(context -> {
            // THEN startup fails naming the property
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining(propertyName);
        });
    }

    @Test
    void defaultsScheduleSettings() {
        // GIVEN no discovery properties
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the schedule settings have their defaults
            DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
            assertThat(properties.recheckAfter()).isEqualTo(Duration.ofDays(30));
            assertThat(properties.transientRetryAfter()).isEqualTo(Duration.ofDays(1));
            assertThat(properties.permanentRetryAfter()).isEqualTo(Duration.ofDays(7));
            assertThat(properties.maxRetryAfter()).isEqualTo(Duration.ofDays(90));
            assertThat(properties.maxFailures()).isEqualTo(6);
            assertThat(properties.jitter()).isEqualTo(0.1);
            assertThat(properties.idlePollInterval()).isEqualTo(Duration.ofMinutes(5));
        });
    }

    @Test
    void bindsScheduleSettings() {
        // GIVEN custom schedule settings
        // WHEN the context starts
        contextRunner
                .withPropertyValues(
                        "indexer.discovery.recheck-after=10d",
                        "indexer.discovery.transient-retry-after=2h",
                        "indexer.discovery.permanent-retry-after=3d",
                        "indexer.discovery.max-retry-after=30d",
                        "indexer.discovery.max-failures=3",
                        "indexer.discovery.jitter=0",
                        "indexer.discovery.idle-poll-interval=1m")
                .run(context -> {
                    // THEN all of them are bound
                    DiscoveryProperties properties = context.getBean(DiscoveryProperties.class);
                    assertThat(properties.recheckAfter()).isEqualTo(Duration.ofDays(10));
                    assertThat(properties.transientRetryAfter()).isEqualTo(Duration.ofHours(2));
                    assertThat(properties.permanentRetryAfter()).isEqualTo(Duration.ofDays(3));
                    assertThat(properties.maxRetryAfter()).isEqualTo(Duration.ofDays(30));
                    assertThat(properties.maxFailures()).isEqualTo(3);
                    assertThat(properties.jitter()).isZero();
                    assertThat(properties.idlePollInterval()).isEqualTo(Duration.ofMinutes(1));
                });
    }

    @ParameterizedTest
    @ValueSource(
            strings = {
                "recheck-after=0s",
                "transient-retry-after=0s",
                "permanent-retry-after=0s",
                "max-retry-after=0s",
                "max-failures=0",
                "idle-poll-interval=0s",
                "jitter=-0.1",
                "jitter=1"
            })
    void rejectsInvalidScheduleSetting(String property) {
        // GIVEN an invalid schedule setting
        String propertyName = "indexer.discovery." + property.substring(0, property.indexOf('='));

        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.discovery." + property).run(context -> {
            // THEN startup fails naming the property
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure()).rootCause().hasMessageContaining(propertyName);
        });
    }

    @Test
    void rejectsMaxRetryAfterBelowPermanentRetryAfter() {
        // GIVEN a cap shorter than the first permanent retry delay
        // WHEN the context starts
        contextRunner
                .withPropertyValues(
                        "indexer.discovery.permanent-retry-after=7d", "indexer.discovery.max-retry-after=1d")
                .run(context -> {
                    // THEN startup fails naming the cap
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("indexer.discovery.max-retry-after");
                });
    }

    @Test
    void defaultsAndBindsMaxRobotsSitemaps() {
        // GIVEN no discovery properties, then a cap of 3
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the cap defaults to 50
            assertThat(context.getBean(DiscoveryProperties.class).maxRobotsSitemaps())
                    .isEqualTo(50);
        });
        contextRunner
                .withPropertyValues("indexer.discovery.max-robots-sitemaps=3")
                .run(context -> {
                    // THEN a configured cap is bound
                    assertThat(context.getBean(DiscoveryProperties.class).maxRobotsSitemaps())
                            .isEqualTo(3);
                });
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(DiscoveryProperties.class)
    static class PropertiesConfiguration {}
}
