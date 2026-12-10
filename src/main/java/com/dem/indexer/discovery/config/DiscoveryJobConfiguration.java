package com.dem.indexer.discovery.config;

import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.Clock;
import java.util.Random;
import java.util.random.RandomGenerator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnDiscoveryRole
public class DiscoveryJobConfiguration {

    @Bean
    Clock discoveryClock() {
        return Clock.systemUTC();
    }

    @Bean
    RandomGenerator discoveryRandom() {
        return new Random();
    }
}
