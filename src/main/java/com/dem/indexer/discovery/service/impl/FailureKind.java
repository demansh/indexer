package com.dem.indexer.discovery.service.impl;

import java.util.Set;
import java.util.regex.Pattern;

enum FailureKind {
    TRANSIENT,
    PERMANENT;

    private static final String ROBOTS_PREFIX = "robots_";
    private static final Set<String> TRANSIENT_REASONS =
            Set.of("timeout", "connect", "http_429", DiscoveryPass.INTERNAL_ERROR);
    private static final Pattern SERVER_ERROR = Pattern.compile("http_5\\d\\d");

    static FailureKind of(String reason) {
        if (reason == null) {
            return PERMANENT;
        }
        String unprefixed = reason.startsWith(ROBOTS_PREFIX) ? reason.substring(ROBOTS_PREFIX.length()) : reason;
        return TRANSIENT_REASONS.contains(unprefixed)
                        || SERVER_ERROR.matcher(unprefixed).matches()
                ? TRANSIENT
                : PERMANENT;
    }
}
