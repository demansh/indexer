package com.dem.indexer.db.repo.model;

import java.time.OffsetDateTime;
import java.util.Objects;

public record StoredRobots(
        long indexPlanId,
        String url,
        Integer httpStatus,
        String fetchError,
        String body,
        boolean bodyTruncated,
        String contentHash,
        String etag,
        String lastModified,
        OffsetDateTime fetchedAt,
        OffsetDateTime changedAt) {

    public StoredRobots {
        Objects.requireNonNull(url, "url");
        Objects.requireNonNull(fetchedAt, "fetchedAt");
        Objects.requireNonNull(changedAt, "changedAt");
    }

    public RobotsAccess access() {
        return RobotsAccess.fromHttpStatus(httpStatus);
    }
}
