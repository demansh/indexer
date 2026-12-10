package com.dem.indexer.db.repo.model;

import java.util.Objects;

public record RobotsFetchResult(
        String url,
        Integer httpStatus,
        String fetchError,
        String body,
        boolean bodyTruncated,
        String etag,
        String lastModified) {

    public RobotsFetchResult {
        Objects.requireNonNull(url, "url");
        if ((httpStatus == null) == (fetchError == null)) {
            throw new IllegalArgumentException("Exactly one of httpStatus and fetchError must be set");
        }
        if (httpStatus != null && (httpStatus < 100 || httpStatus > 599)) {
            throw new IllegalArgumentException("Invalid HTTP status: " + httpStatus);
        }
        boolean success = httpStatus != null && isSuccess(httpStatus);
        if (success != (body != null)) {
            throw new IllegalArgumentException("A body is required for a 2xx status and forbidden otherwise");
        }
        if (bodyTruncated && body == null) {
            throw new IllegalArgumentException("Only a stored body can be truncated");
        }
    }

    public static RobotsFetchResult response(
            String url, int httpStatus, String body, boolean bodyTruncated, String etag, String lastModified) {
        if (isSuccess(httpStatus)) {
            return new RobotsFetchResult(
                    url, httpStatus, null, Objects.requireNonNull(body, "body"), bodyTruncated, etag, lastModified);
        }
        return new RobotsFetchResult(url, httpStatus, null, null, false, etag, lastModified);
    }

    public static RobotsFetchResult error(String url, String fetchError) {
        return new RobotsFetchResult(
                url, null, Objects.requireNonNull(fetchError, "fetchError"), null, false, null, null);
    }

    public static boolean isSuccess(int httpStatus) {
        return httpStatus >= 200 && httpStatus <= 299;
    }
}
