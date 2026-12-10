package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.discovery.config.DiscoveryProperties;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.time.Duration;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Flow;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

final class RedirectingFetcher {

    static final int MAX_REDIRECTS = 5;

    private static final Set<Integer> REDIRECT_STATUSES = Set.of(301, 302, 303, 307, 308);
    private static final Set<String> ALLOWED_SCHEMES = Set.of("http", "https");
    private static final int HTTP_OK = 200;

    private final HttpClient httpClient;
    private final Duration headersTimeout;
    private final Duration bodyReadTimeout;
    private final String userAgent;

    RedirectingFetcher(HttpClient httpClient, DiscoveryProperties properties) {
        if (properties.userAgent() == null || properties.userAgent().isBlank()) {
            throw new IllegalStateException("indexer.discovery.user-agent is not set");
        }
        this.httpClient = httpClient;
        this.headersTimeout = properties.headersTimeout();
        this.bodyReadTimeout = properties.bodyReadTimeout();
        this.userAgent = properties.userAgent();
    }

    FetchedResponse fetchOk(URI start) throws FetchException, InterruptedException {
        FetchedResponse fetched = fetch(start, ConditionalRequest.NONE);
        if (fetched.status() != HTTP_OK) {
            discard(fetched);
            throw new FetchException(FetchFailure.http(fetched.status()));
        }
        return fetched;
    }

    FetchedResponse fetch(URI start, ConditionalRequest conditional) throws FetchException, InterruptedException {
        URI current = start;
        Set<URI> visited = new HashSet<>(List.of(start));
        for (int redirects = 0; ; redirects++) {
            boolean isConditional = conditional.appliesTo(current);
            HttpResponse<Flow.Publisher<List<ByteBuffer>>> response =
                    send(current, isConditional ? conditional : ConditionalRequest.NONE);
            if (!REDIRECT_STATUSES.contains(response.statusCode())) {
                return new FetchedResponse(current, response, isConditional);
            }
            response.body().subscribe(LimitedBodySubscriber.discarding());
            URI next = redirectTarget(current, response);
            if (redirects >= MAX_REDIRECTS || !visited.add(next)) {
                throw new FetchException(FetchFailure.tooManyRedirects());
            }
            current = next;
        }
    }

    ReadBody readBodyMarkingTruncation(FetchedResponse fetched, int maxBytes)
            throws FetchException, InterruptedException {
        byte[] bytes = readBody(fetched, maxBytes + 1);
        if (bytes.length <= maxBytes) {
            return new ReadBody(bytes, false);
        }
        return new ReadBody(Arrays.copyOf(bytes, maxBytes), true);
    }

    byte[] readBody(FetchedResponse fetched, int maxBytes) throws FetchException, InterruptedException {
        LimitedBodySubscriber subscriber = new LimitedBodySubscriber(maxBytes);
        fetched.response().body().subscribe(subscriber);
        try {
            return subscriber.body().get(bodyReadTimeout.toNanos(), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            subscriber.cancel();
            throw new FetchException(FetchFailure.timeout());
        } catch (InterruptedException e) {
            subscriber.cancel();
            throw e;
        } catch (ExecutionException e) {
            throw new FetchException(bodyFailure(e.getCause()));
        }
    }

    void discard(FetchedResponse fetched) {
        fetched.response().body().subscribe(LimitedBodySubscriber.discarding());
    }

    private HttpResponse<Flow.Publisher<List<ByteBuffer>>> send(URI uri, ConditionalRequest conditional)
            throws FetchException, InterruptedException {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(uri)
                    .timeout(headersTimeout)
                    .header("User-Agent", userAgent)
                    .GET();
            if (conditional.etag() != null) {
                request.header("If-None-Match", conditional.etag());
            }
            if (conditional.lastModified() != null) {
                request.header("If-Modified-Since", conditional.lastModified());
            }
            return httpClient.send(request.build(), HttpResponse.BodyHandlers.ofPublisher());
        } catch (IOException e) {
            throw new FetchException(FetchFailure.fromIoException(e));
        } catch (IllegalArgumentException e) {
            throw new FetchException(FetchFailure.dns());
        }
    }

    private static URI redirectTarget(URI current, HttpResponse<?> response) throws FetchException {
        String location = response.headers()
                .firstValue("Location")
                .map(String::strip)
                .filter(value -> !value.isEmpty())
                .orElseThrow(() -> new FetchException(FetchFailure.badRedirect()));
        try {
            URI target = current.resolve(new URI(location));
            String scheme = target.getScheme();
            if (scheme == null
                    || !ALLOWED_SCHEMES.contains(scheme.toLowerCase(Locale.ROOT))
                    || target.getHost() == null) {
                throw new FetchException(FetchFailure.badRedirect());
            }
            return normalize(target);
        } catch (URISyntaxException | IllegalArgumentException e) {
            throw new FetchException(FetchFailure.badRedirect());
        }
    }

    private static URI normalize(URI target) {
        String path = target.getRawPath() == null || target.getRawPath().isEmpty() ? "/" : target.getRawPath();
        String query = target.getRawQuery() == null ? "" : "?" + target.getRawQuery();
        return URI.create(
                target.getScheme().toLowerCase(Locale.ROOT) + "://" + target.getRawAuthority() + path + query);
    }

    private static FetchFailure bodyFailure(Throwable cause) {
        return switch (cause) {
            case IOException ioException -> FetchFailure.fromIoException(ioException);
            default -> FetchFailure.connect();
        };
    }
}
