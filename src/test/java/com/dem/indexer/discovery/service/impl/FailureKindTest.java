package com.dem.indexer.discovery.service.impl;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class FailureKindTest {

    static Stream<Arguments> fetchFailures() {
        return Stream.of(
                Arguments.of(FetchFailure.dns(), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.connect(), FailureKind.TRANSIENT),
                Arguments.of(FetchFailure.tls(), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.timeout(), FailureKind.TRANSIENT),
                Arguments.of(FetchFailure.http(400), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.http(403), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.http(404), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.http(410), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.http(429), FailureKind.TRANSIENT),
                Arguments.of(FetchFailure.http(500), FailureKind.TRANSIENT),
                Arguments.of(FetchFailure.http(503), FailureKind.TRANSIENT),
                Arguments.of(FetchFailure.http(599), FailureKind.TRANSIENT),
                Arguments.of(FetchFailure.http(204), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.http(600), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.tooManyRedirects(), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.badRedirect(), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.notHtml(), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.html(), FailureKind.PERMANENT),
                Arguments.of(FetchFailure.foreignHost(), FailureKind.PERMANENT));
    }

    @ParameterizedTest
    @MethodSource("fetchFailures")
    void classifiesFetchFailure(FetchFailure failure, FailureKind expected) {
        // GIVEN a homepage failure reason
        // WHEN it is classified
        // THEN its kind matches the error classes
        assertThat(FailureKind.of(failure.reason())).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("fetchFailures")
    void classifiesRobotsFailureLikeHomepageFailure(FetchFailure failure, FailureKind expected) {
        // GIVEN the same reason with the robots_ prefix
        // WHEN it is classified
        // THEN the prefix does not change its kind
        assertThat(FailureKind.of(failure.withPrefix("robots_").reason())).isEqualTo(expected);
    }

    @ParameterizedTest
    @MethodSource("otherReasons")
    void classifiesOtherReasons(String reason, FailureKind expected) {
        // GIVEN a reason that does not come from a fetch
        // WHEN it is classified
        // THEN internal errors are transient, no_sitemap and unknown reasons are permanent
        assertThat(FailureKind.of(reason)).isEqualTo(expected);
    }

    static Stream<Arguments> otherReasons() {
        return Stream.of(
                Arguments.of(DiscoveryPass.INTERNAL_ERROR, FailureKind.TRANSIENT),
                Arguments.of("no_sitemap", FailureKind.PERMANENT),
                Arguments.of("something_new", FailureKind.PERMANENT),
                Arguments.of("", FailureKind.PERMANENT),
                Arguments.of(null, FailureKind.PERMANENT));
    }
}
