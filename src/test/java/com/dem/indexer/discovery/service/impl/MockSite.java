package com.dem.indexer.discovery.service.impl;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executors;

final class MockSite implements AutoCloseable {

    static final String URLSET =
            "<urlset xmlns=\"http://www.sitemaps.org/schemas/sitemap/0.9\"><url><loc>https://a.test/</loc></url></urlset>";

    record Request(String path, String userAgent, String ifNoneMatch, String ifModifiedSince) {}

    private final HttpServer server;
    private final Map<String, HttpHandler> handlers = new ConcurrentHashMap<>();
    private final List<Request> requests = new CopyOnWriteArrayList<>();

    private MockSite(HttpServer server) {
        this.server = server;
    }

    static MockSite start() {
        try {
            HttpServer server = HttpServer.create(new InetSocketAddress(0), 0);
            MockSite site = new MockSite(server);
            server.createContext("/", site::dispatch);
            server.setExecutor(Executors.newVirtualThreadPerTaskExecutor());
            server.start();
            return site;
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    int port() {
        return server.getAddress().getPort();
    }

    URI root(String host) {
        return URI.create("http://" + host + ":" + port() + "/");
    }

    String rootUrl() {
        return root("localhost").toString();
    }

    MockSite on(String path, HttpHandler handler) {
        handlers.put(path, handler);
        return this;
    }

    MockSite html(String path) {
        return on(path, exchange -> respond(exchange, 200, "text/html", "<html><body>hi</body></html>"));
    }

    MockSite robotsTxt() {
        return on("/robots.txt", exchange -> respond(exchange, 200, "text/plain", "User-agent: *\nDisallow:\n"));
    }

    MockSite sitemapXml() {
        return on("/sitemap.xml", exchange -> respond(exchange, 200, "application/xml", URLSET));
    }

    MockSite healthy() {
        return html("/").robotsTxt().sitemapXml();
    }

    MockSite redirect(String path, int status, String location) {
        return on(path, exchange -> {
            exchange.getResponseHeaders().add("Location", location);
            exchange.sendResponseHeaders(status, -1);
            exchange.close();
        });
    }

    List<Request> requests() {
        return List.copyOf(requests);
    }

    static void respond(HttpExchange exchange, int status, String contentType, String body) throws IOException {
        byte[] bytes = body.getBytes(StandardCharsets.UTF_8);
        if (contentType != null) {
            exchange.getResponseHeaders().add("Content-Type", contentType);
        }
        exchange.sendResponseHeaders(status, bytes.length == 0 ? -1 : bytes.length);
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(bytes);
        }
    }

    static void streamBytes(HttpExchange exchange, String contentType, int size) throws IOException {
        streamBytes(exchange, contentType, "", size);
    }

    static void streamBytes(HttpExchange exchange, String contentType, String prefix, int size) throws IOException {
        exchange.getResponseHeaders().add("Content-Type", contentType);
        exchange.sendResponseHeaders(200, 0);
        byte[] prefixBytes = prefix.getBytes(StandardCharsets.UTF_8);
        byte[] chunk = new byte[8192];
        Arrays.fill(chunk, (byte) 'a');
        try (OutputStream out = exchange.getResponseBody()) {
            out.write(prefixBytes);
            for (int written = prefixBytes.length; written < size; written += chunk.length) {
                out.write(chunk, 0, Math.min(chunk.length, size - written));
            }
        } catch (IOException ignored) {
            exchange.close();
        }
    }

    @Override
    public void close() {
        server.stop(0);
    }

    private void dispatch(HttpExchange exchange) throws IOException {
        String path = exchange.getRequestURI().getPath();
        requests.add(new Request(
                path,
                exchange.getRequestHeaders().getFirst("User-Agent"),
                exchange.getRequestHeaders().getFirst("If-None-Match"),
                exchange.getRequestHeaders().getFirst("If-Modified-Since")));
        HttpHandler handler = handlers.get(path);
        if (handler == null) {
            respond(exchange, 404, "text/plain", "not found");
            return;
        }
        try {
            handler.handle(exchange);
        } catch (IOException ignored) {
            exchange.close();
        }
    }
}
