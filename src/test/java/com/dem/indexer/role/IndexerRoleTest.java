package com.dem.indexer.role;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

class IndexerRoleTest {

    private final ApplicationContextRunner contextRunner =
            new ApplicationContextRunner().withUserConfiguration(RoleBeansConfiguration.class);

    @Test
    void defaultsToApiRole() {
        // GIVEN no role property
        // WHEN the context starts
        contextRunner.run(context -> {
            // THEN the api role is selected and only api beans are active
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(IndexerProperties.class).role()).isEqualTo(IndexerRole.API);
            assertThat(context).hasSingleBean(ApiMarker.class);
            assertThat(context).doesNotHaveBean(DiscoveryMarker.class);
            assertThat(context).doesNotHaveBean(WorkerMarker.class);
        });
    }

    @ParameterizedTest
    @CsvSource({"api, API", "discovery, DISCOVERY", "worker, WORKER"})
    void startsWithValidRole(String propertyValue, IndexerRole expectedRole) {
        // GIVEN a valid role property
        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.role=" + propertyValue).run(context -> {
            // THEN the role is bound and exactly one role bean is active
            assertThat(context).hasNotFailed();
            assertThat(context.getBean(IndexerProperties.class).role()).isEqualTo(expectedRole);
            assertThat(context.getBeansOfType(RoleMarker.class).values())
                    .singleElement()
                    .extracting(RoleMarker::role)
                    .isEqualTo(expectedRole);
        });
    }

    @Test
    void failsWithUnknownRole() {
        // GIVEN an unknown role property
        // WHEN the context starts
        contextRunner.withPropertyValues("indexer.role=unknown").run(context -> {
            // THEN startup fails with a binding error naming the property and the value
            assertThat(context).hasFailed();
            assertThat(context.getStartupFailure())
                    .rootCause()
                    .hasMessageContaining("unknown")
                    .hasMessageContaining(IndexerRole.class.getName());
            assertThat(context.getStartupFailure()).hasMessageContaining("indexer.role");
        });
    }

    interface RoleMarker {
        IndexerRole role();
    }

    record ApiMarker() implements RoleMarker {
        public IndexerRole role() {
            return IndexerRole.API;
        }
    }

    record DiscoveryMarker() implements RoleMarker {
        public IndexerRole role() {
            return IndexerRole.DISCOVERY;
        }
    }

    record WorkerMarker() implements RoleMarker {
        public IndexerRole role() {
            return IndexerRole.WORKER;
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableConfigurationProperties(IndexerProperties.class)
    static class RoleBeansConfiguration {

        @Bean
        @ConditionalOnApiRole
        ApiMarker apiMarker() {
            return new ApiMarker();
        }

        @Bean
        @ConditionalOnDiscoveryRole
        DiscoveryMarker discoveryMarker() {
            return new DiscoveryMarker();
        }

        @Bean
        @ConditionalOnWorkerRole
        WorkerMarker workerMarker() {
            return new WorkerMarker();
        }
    }
}
