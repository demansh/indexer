package com.dem.indexer.discovery.model;

import com.dem.indexer.db.repo.model.RobotsFetchResult;
import java.util.Objects;

public record RobotsStepOutcome(RobotsFetchResult observed, RobotsRules rules, String failureReason) {

    private static final int HTTP_NOT_MODIFIED = 304;

    public RobotsStepOutcome {
        Objects.requireNonNull(observed, "observed");
        if ((rules == null) == (failureReason == null)) {
            throw new IllegalArgumentException("Exactly one of rules and failureReason must be set");
        }
    }

    public static RobotsStepOutcome success(RobotsFetchResult observed, RobotsRules rules) {
        return new RobotsStepOutcome(observed, Objects.requireNonNull(rules, "rules"), null);
    }

    public static RobotsStepOutcome failed(RobotsFetchResult observed, String failureReason) {
        return new RobotsStepOutcome(observed, null, Objects.requireNonNull(failureReason, "failureReason"));
    }

    public boolean isSuccess() {
        return rules != null;
    }

    public boolean isNotModified() {
        return isSuccess() && Objects.equals(observed.httpStatus(), HTTP_NOT_MODIFIED);
    }
}
