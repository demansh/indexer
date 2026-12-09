package com.dem.indexer.discovery.service.impl;

import java.io.IOException;
import java.net.UnknownHostException;
import java.net.http.HttpConnectTimeoutException;
import java.net.http.HttpTimeoutException;
import java.nio.channels.UnresolvedAddressException;
import javax.net.ssl.SSLException;

record FetchFailure(String reason, Stage stage) {

    enum Stage {
        DNS,
        CONNECTION,
        TIMEOUT,
        RESPONSE,
        CONTENT
    }

    static FetchFailure dns() {
        return new FetchFailure("dns", Stage.DNS);
    }

    static FetchFailure connect() {
        return new FetchFailure("connect", Stage.CONNECTION);
    }

    static FetchFailure tls() {
        return new FetchFailure("tls", Stage.CONNECTION);
    }

    static FetchFailure timeout() {
        return new FetchFailure("timeout", Stage.TIMEOUT);
    }

    static FetchFailure http(int statusCode) {
        return new FetchFailure("http_" + statusCode, Stage.RESPONSE);
    }

    static FetchFailure tooManyRedirects() {
        return new FetchFailure("too_many_redirects", Stage.RESPONSE);
    }

    static FetchFailure badRedirect() {
        return new FetchFailure("bad_redirect", Stage.RESPONSE);
    }

    static FetchFailure notHtml() {
        return new FetchFailure("not_html", Stage.CONTENT);
    }

    static FetchFailure html() {
        return new FetchFailure("html", Stage.CONTENT);
    }

    static FetchFailure tooLarge() {
        return new FetchFailure("too_large", Stage.CONTENT);
    }

    static FetchFailure foreignHost() {
        return new FetchFailure("foreign_host", Stage.CONTENT);
    }

    static FetchFailure fromIoException(IOException exception) {
        for (Throwable cause = exception; cause != null; cause = cause.getCause()) {
            switch (cause) {
                case HttpConnectTimeoutException ignored -> {
                    return connect();
                }
                case HttpTimeoutException ignored -> {
                    return timeout();
                }
                case UnknownHostException ignored -> {
                    return dns();
                }
                case UnresolvedAddressException ignored -> {
                    return dns();
                }
                case SSLException ignored -> {
                    return tls();
                }
                default -> {}
            }
        }
        return connect();
    }

    boolean isFurtherThan(FetchFailure other) {
        return stage.compareTo(other.stage) > 0;
    }

    FetchFailure withPrefix(String prefix) {
        return new FetchFailure(prefix + reason, stage);
    }
}
