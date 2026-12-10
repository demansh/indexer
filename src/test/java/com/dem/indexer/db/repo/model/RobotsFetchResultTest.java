package com.dem.indexer.db.repo.model;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class RobotsFetchResultTest {

    private static final String URL = "https://www.a.com/robots.txt";

    @Test
    void successfulResponseKeepsBodyAndValidators() {
        // GIVEN a 200 response with a truncated body and validators
        // WHEN the result is created
        RobotsFetchResult result = RobotsFetchResult.response(URL, 200, "User-agent: *", true, "\"e\"", "lm");

        // THEN all values are kept
        assertThat(result).isEqualTo(new RobotsFetchResult(URL, 200, null, "User-agent: *", true, "\"e\"", "lm"));
    }

    @Test
    void nonSuccessfulResponseDropsBody() {
        // GIVEN a 404 response with an error page
        // WHEN the result is created
        RobotsFetchResult result = RobotsFetchResult.response(URL, 404, "<html>not found</html>", true, null, null);

        // THEN no body is kept
        assertThat(result.body()).isNull();
        assertThat(result.bodyTruncated()).isFalse();
    }

    @Test
    void successfulResponseRequiresBody() {
        // GIVEN a 200 response without a body
        // WHEN the result is created
        // THEN it is rejected
        assertThatThrownBy(() -> RobotsFetchResult.response(URL, 200, null, false, null, null))
                .isInstanceOf(NullPointerException.class);
    }

    @Test
    void fetchErrorHasNoStatusBodyOrValidators() {
        // GIVEN a fetch that failed
        // WHEN the result is created
        RobotsFetchResult result = RobotsFetchResult.error(URL, "connect timed out");

        // THEN only the URL and the error are set
        assertThat(result).isEqualTo(new RobotsFetchResult(URL, null, "connect timed out", null, false, null, null));
    }

    @Test
    void constructorRejectsInconsistentOutcome() {
        // GIVEN outcomes that break the table constraints
        // WHEN they are created
        // THEN they are rejected
        assertThatThrownBy(() -> new RobotsFetchResult(URL, 200, "error", "body", false, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RobotsFetchResult(URL, null, null, null, false, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RobotsFetchResult(URL, 404, null, "body", false, null, null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new RobotsFetchResult(URL, 99, null, null, false, null, null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
