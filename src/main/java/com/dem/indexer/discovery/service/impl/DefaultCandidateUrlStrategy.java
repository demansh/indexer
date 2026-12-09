package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.discovery.service.interfaces.CandidateUrlStrategy;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.net.URI;
import java.util.List;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultCandidateUrlStrategy implements CandidateUrlStrategy {

    private static final List<String> SCHEMES = List.of("https", "http");

    @Override
    public List<URI> candidates(String domain) {
        List<String> hosts = List.of(domain, "www." + domain);
        return SCHEMES.stream()
                .flatMap(scheme -> hosts.stream().map(host -> URI.create(scheme + "://" + host + "/")))
                .toList();
    }
}
