package com.dem.indexer.discovery.service.impl;

import java.net.URI;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Flow;

record FetchedResponse(URI uri, HttpResponse<Flow.Publisher<List<ByteBuffer>>> response, boolean wasConditional) {

    private static final Set<String> HTML_MEDIA_TYPES = Set.of("text/html", "application/xhtml+xml");

    int status() {
        return response.statusCode();
    }

    Optional<String> header(String name) {
        return response.headers().firstValue(name);
    }

    boolean hasHtmlMediaType() {
        return mediaType().filter(HTML_MEDIA_TYPES::contains).isPresent();
    }

    private Optional<String> mediaType() {
        return header("Content-Type")
                .map(value -> value.split(";", 2)[0].strip().toLowerCase(Locale.ROOT));
    }
}
