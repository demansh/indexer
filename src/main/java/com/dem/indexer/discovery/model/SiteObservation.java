package com.dem.indexer.discovery.model;

import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoveryStatus;
import java.util.Objects;
import java.util.Optional;

public record SiteObservation(
        DiscoveryResult result,
        Optional<FailedStep> failedStep,
        Optional<RobotsStepOutcome> robots,
        Optional<SitemapFinderResult> sitemaps) {

    public SiteObservation {
        Objects.requireNonNull(result, "result");
        Objects.requireNonNull(failedStep, "failedStep");
        Objects.requireNonNull(robots, "robots");
        Objects.requireNonNull(sitemaps, "sitemaps");
        if ((result.status() == DiscoveryStatus.SUCCESS) == failedStep.isPresent()) {
            throw new IllegalArgumentException("A failed step is required for a failed result and forbidden otherwise");
        }
    }

    public static SiteObservation siteCheckFailed(DiscoveryResult result) {
        return new SiteObservation(result, Optional.of(FailedStep.SITE), Optional.empty(), Optional.empty());
    }

    public static SiteObservation robotsFailed(DiscoveryResult result, RobotsStepOutcome robots) {
        return new SiteObservation(result, Optional.of(FailedStep.ROBOTS), Optional.of(robots), Optional.empty());
    }

    public static SiteObservation noSitemap(
            DiscoveryResult result, RobotsStepOutcome robots, SitemapFinderResult sitemaps) {
        return new SiteObservation(result, Optional.of(FailedStep.SITEMAP), Optional.of(robots), Optional.of(sitemaps));
    }

    public static SiteObservation success(
            DiscoveryResult result, RobotsStepOutcome robots, SitemapFinderResult sitemaps) {
        return new SiteObservation(result, Optional.empty(), Optional.of(robots), Optional.of(sitemaps));
    }

    public static SiteObservation internalError(DiscoveryResult result) {
        return new SiteObservation(result, Optional.of(FailedStep.INTERNAL), Optional.empty(), Optional.empty());
    }
}
