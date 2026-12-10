package com.dem.indexer.discovery.service.impl;

import java.net.URI;
import java.util.Objects;

record ConditionalRequest(URI uri, String etag, String lastModified) {

    static final ConditionalRequest NONE = new ConditionalRequest(null, null, null);

    static ConditionalRequest of(URI uri, String etag, String lastModified) {
        Objects.requireNonNull(uri, "uri");
        if (etag == null && lastModified == null) {
            return NONE;
        }
        return new ConditionalRequest(uri, etag, lastModified);
    }

    boolean appliesTo(URI target) {
        return uri != null && uri.toString().equals(target.toString());
    }
}
