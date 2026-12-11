package com.dem.indexer.discovery.model;

import java.util.Objects;
import java.util.Optional;

public record SiteCheckOutcome(String canonicalUrl, Optional<Homepage> homepage, String failureReason) {

    public SiteCheckOutcome {
        Objects.requireNonNull(homepage, "homepage");
        if ((canonicalUrl == null) == (failureReason == null)) {
            throw new IllegalArgumentException("Exactly one of canonicalUrl and failureReason must be set");
        }
        if (canonicalUrl == null && homepage.isPresent()) {
            throw new IllegalArgumentException("A failed site check has no homepage");
        }
    }

    public static SiteCheckOutcome success(String canonicalUrl, Homepage homepage) {
        return new SiteCheckOutcome(Objects.requireNonNull(canonicalUrl, "canonicalUrl"), Optional.of(homepage), null);
    }

    public static SiteCheckOutcome failed(String failureReason) {
        return new SiteCheckOutcome(null, Optional.empty(), Objects.requireNonNull(failureReason, "failureReason"));
    }

    public boolean isSuccess() {
        return canonicalUrl != null;
    }
}
