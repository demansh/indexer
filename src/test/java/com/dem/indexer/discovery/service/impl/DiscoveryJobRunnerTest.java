package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import com.dem.indexer.discovery.service.interfaces.DiscoveryJobService;
import java.time.Duration;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.io.ByteArrayResource;

class DiscoveryJobRunnerTest {

    private final ApplicationContextRunner contextRunner = new ApplicationContextRunner()
            .withUserConfiguration(JobServiceConfiguration.class, DiscoveryJobRunner.class)
            .withPropertyValues("indexer.discovery.input-file=classpath:top-1m.txt");

    @Test
    void existsInDiscoveryRoleWhenEnabled() {
        // GIVEN the discovery role with discovery enabled
        // WHEN the context starts
        contextRunner
                .withPropertyValues("indexer.role=discovery", "indexer.discovery.enabled=true")
                .run(context -> {
                    // THEN the runner is created
                    assertThat(context).hasSingleBean(DiscoveryJobRunner.class);
                });
    }

    @ParameterizedTest
    @CsvSource(
            nullValues = "null",
            value = {"discovery, null", "discovery, false", "api, true", "worker, true", "null, true"})
    void doesNotExistInOtherRolesOrWhenNotEnabled(String role, String enabled) {
        // GIVEN a role and an enabled flag that do not both allow the job
        String[] properties = Stream.of(
                        role == null ? null : "indexer.role=" + role,
                        enabled == null ? null : "indexer.discovery.enabled=" + enabled)
                .filter(Objects::nonNull)
                .toArray(String[]::new);

        // WHEN the context starts
        contextRunner.withPropertyValues(properties).run(context -> {
            // THEN no runner is created
            assertThat(context).hasNotFailed();
            assertThat(context).doesNotHaveBean(DiscoveryJobRunner.class);
        });
    }

    @Test
    void failsToStartWithoutInputFile() {
        // GIVEN the discovery role with discovery enabled and no input file
        // WHEN the context starts
        new ApplicationContextRunner()
                .withUserConfiguration(JobServiceConfiguration.class, DiscoveryJobRunner.class)
                .withPropertyValues("indexer.role=discovery", "indexer.discovery.enabled=true")
                .run(context -> {
                    // THEN startup fails naming the missing property
                    assertThat(context).hasFailed();
                    assertThat(context.getStartupFailure())
                            .rootCause()
                            .hasMessageContaining("indexer.discovery.input-file is not set");
                });
    }

    @Test
    void stopRequestsStopAndWaitsForJob() throws InterruptedException {
        // GIVEN a started job that runs until stop is requested
        CountDownLatch jobStarted = new CountDownLatch(1);
        AtomicBoolean jobFinished = new AtomicBoolean();
        DiscoveryJobService jobService = jobService(stopRequested -> {
            jobStarted.countDown();
            while (!stopRequested.getAsBoolean()) {
                Thread.onSpinWait();
            }
            jobFinished.set(true);
        });
        DiscoveryJobRunner runner = new DiscoveryJobRunner(jobService, properties());
        runner.start();
        runner.startJob();
        assertThat(jobStarted.await(5, TimeUnit.SECONDS)).isTrue();

        // WHEN the runner stops
        runner.stop();

        // THEN the job has finished and the runner is no longer running
        assertThat(jobFinished).isTrue();
        assertThat(runner.isRunning()).isFalse();
    }

    private static DiscoveryProperties properties() {
        Duration timeout = Duration.ofSeconds(1);
        return new DiscoveryProperties(
                new ByteArrayResource(new byte[0]),
                1,
                timeout,
                timeout,
                timeout,
                "indexer-test",
                true,
                1,
                1,
                1,
                Duration.ofMillis(100),
                1,
                Duration.ofDays(30),
                Duration.ofDays(1),
                Duration.ofDays(7),
                Duration.ofDays(90),
                6,
                0.1,
                Duration.ofMinutes(5),
                50);
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(DiscoveryProperties.class)
    static class JobServiceConfiguration {

        @Bean
        DiscoveryJobService discoveryJobService() {
            return jobService(stopRequested -> {});
        }
    }

    private static DiscoveryJobService jobService(Consumer<BooleanSupplier> job) {
        return new DiscoveryJobService() {
            @Override
            public void run(BooleanSupplier stopRequested) {
                job.accept(stopRequested);
            }

            @Override
            public DiscoveryPassSummary runPass(BooleanSupplier stopRequested) {
                throw new UnsupportedOperationException();
            }
        };
    }
}
