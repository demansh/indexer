package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.SiteRobotsRepository;
import com.dem.indexer.db.repo.model.RobotsFetchResult;
import com.dem.indexer.db.repo.model.StoredRobots;
import com.dem.indexer.discovery.config.RobotsProperties;
import com.dem.indexer.discovery.service.interfaces.RobotsStorageService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.Objects;
import java.util.Optional;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

@Component
@ConditionalOnDiscoveryRole
public class DefaultRobotsStorageService implements RobotsStorageService {

    private final SiteRobotsRepository repository;
    private final Duration maxAge;
    private final Clock clock;

    public DefaultRobotsStorageService(SiteRobotsRepository repository, RobotsProperties properties, Clock clock) {
        this.repository = repository;
        this.maxAge = properties.maxAge();
        this.clock = clock;
    }

    @Override
    @Transactional
    public StoredRobots save(long indexPlanId, RobotsFetchResult result) {
        Objects.requireNonNull(result, "result");
        OffsetDateTime now = now();
        String contentHash = result.body() == null ? null : sha256(result.body());
        OffsetDateTime changedAt = repository
                .fetchBySite(indexPlanId)
                .filter(previous -> Objects.equals(previous.httpStatus(), result.httpStatus())
                        && Objects.equals(previous.contentHash(), contentHash))
                .map(StoredRobots::changedAt)
                .orElse(now);
        StoredRobots robots = new StoredRobots(
                indexPlanId,
                result.url(),
                result.httpStatus(),
                result.fetchError(),
                result.body(),
                result.bodyTruncated(),
                contentHash,
                result.etag(),
                result.lastModified(),
                now,
                changedAt);
        repository.upsert(robots);
        return robots;
    }

    @Override
    @Transactional
    public boolean confirmNotModified(long indexPlanId, String etag, String lastModified) {
        return repository.updateValidators(indexPlanId, etag, lastModified, now()) > 0;
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<StoredRobots> fetch(long indexPlanId) {
        return repository.fetchBySite(indexPlanId);
    }

    @Override
    @Transactional(readOnly = true)
    public boolean needsRefresh(long indexPlanId) {
        return repository.fetchBySite(indexPlanId).map(this::isStale).orElse(true);
    }

    @Override
    public boolean isStale(StoredRobots stored) {
        Objects.requireNonNull(stored, "stored");
        return stored.fetchedAt().isBefore(now().minus(maxAge));
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(clock).truncatedTo(ChronoUnit.MICROS);
    }

    private static String sha256(String body) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(body.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("SHA-256 is not available", e);
        }
    }
}
