package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.discovery.model.SitemapRejection;
import java.util.Locale;
import java.util.Optional;

record SiteHosts(String bareHost) {

    private static final String WWW_PREFIX = "www.";

    static SiteHosts of(String host) {
        String lowercase = host.toLowerCase(Locale.ROOT);
        return new SiteHosts(lowercase.startsWith(WWW_PREFIX) ? lowercase.substring(WWW_PREFIX.length()) : lowercase);
    }

    Optional<SitemapRejection> rejection(String host) {
        if (host == null) {
            return Optional.of(SitemapRejection.FOREIGN_HOST);
        }
        String lowercase = host.toLowerCase(Locale.ROOT);
        if (lowercase.equals(bareHost) || lowercase.equals(WWW_PREFIX + bareHost)) {
            return Optional.empty();
        }
        return lowercase.endsWith("." + bareHost)
                ? Optional.of(SitemapRejection.SUBDOMAIN)
                : Optional.of(SitemapRejection.FOREIGN_HOST);
    }
}
