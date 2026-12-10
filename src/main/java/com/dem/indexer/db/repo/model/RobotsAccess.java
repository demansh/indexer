package com.dem.indexer.db.repo.model;

public enum RobotsAccess {
    RULES,
    ALLOW_ALL,
    DISALLOW_ALL;

    public static RobotsAccess fromHttpStatus(Integer httpStatus) {
        if (httpStatus == null || httpStatus >= 500) {
            return DISALLOW_ALL;
        }
        if (RobotsFetchResult.isSuccess(httpStatus)) {
            return RULES;
        }
        return ALLOW_ALL;
    }
}
