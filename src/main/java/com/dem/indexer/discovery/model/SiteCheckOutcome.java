package com.dem.indexer.discovery.model;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import java.util.Objects;
import java.util.Optional;

public record SiteCheckOutcome(DiscoveryResult result, Optional<Homepage> homepage) {

    public SiteCheckOutcome {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(homepage, "homepage");
    }

    public static SiteCheckOutcome withoutHomepage(DiscoveryResult result) {
        return new SiteCheckOutcome(result, Optional.empty());
    }

    public static SiteCheckOutcome withHomepage(DiscoveryResult result, Homepage homepage) {
        return new SiteCheckOutcome(result, Optional.of(homepage));
    }
}
