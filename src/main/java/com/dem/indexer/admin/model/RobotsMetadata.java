package com.dem.indexer.admin.model;

import com.dem.indexer.db.repo.model.RobotsAccess;
import com.dem.indexer.db.repo.model.StoredRobots;
import java.time.OffsetDateTime;

public record RobotsMetadata(
        String url,
        Integer httpStatus,
        String fetchError,
        RobotsAccess access,
        Integer bodyLength,
        boolean bodyTruncated,
        String contentHash,
        String etag,
        String lastModified,
        OffsetDateTime fetchedAt,
        OffsetDateTime changedAt) {

    public static RobotsMetadata of(StoredRobots robots) {
        return new RobotsMetadata(
                robots.url(),
                robots.httpStatus(),
                robots.fetchError(),
                robots.access(),
                robots.body() == null ? null : robots.body().length(),
                robots.bodyTruncated(),
                robots.contentHash(),
                robots.etag(),
                robots.lastModified(),
                robots.fetchedAt(),
                robots.changedAt());
    }
}
