package com.dem.indexer.discovery.config;

import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.net.http.HttpClient;
import java.util.concurrent.Executors;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Configuration(proxyBeanMethods = false)
@ConditionalOnDiscoveryRole
public class DiscoveryHttpClientConfiguration {

    @Bean(destroyMethod = "shutdownNow")
    HttpClient discoveryHttpClient(DiscoveryProperties properties) {
        return HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .followRedirects(HttpClient.Redirect.NEVER)
                .connectTimeout(properties.connectTimeout())
                .executor(Executors.newVirtualThreadPerTaskExecutor())
                .build();
    }
}
