package com.dem.indexer.discovery.config;

import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.Clock;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnDiscoveryRole
public class ClearanceJobConfiguration {

    @Bean
    Clock clearanceClock() {
        return Clock.systemUTC();
    }
}
