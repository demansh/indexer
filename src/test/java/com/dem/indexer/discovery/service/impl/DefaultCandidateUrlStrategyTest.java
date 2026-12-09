package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.URI;
import org.junit.jupiter.api.Test;

class DefaultCandidateUrlStrategyTest {

    @Test
    void ordersHttpsBeforeHttpAndBareBeforeWww() {
        // GIVEN the default strategy
        DefaultCandidateUrlStrategy strategy = new DefaultCandidateUrlStrategy();

        // WHEN candidates are built for a domain
        var candidates = strategy.candidates("example.com");

        // THEN they go https bare, https www, http bare, http www
        assertThat(candidates)
                .containsExactly(
                        URI.create("https://example.com/"),
                        URI.create("https://www.example.com/"),
                        URI.create("http://example.com/"),
                        URI.create("http://www.example.com/"));
    }
}
