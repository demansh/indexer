package com.dem.indexer.discovery.model;

import java.util.Arrays;
import java.util.Objects;

public record Homepage(String finalUrl, byte[] body) {

    public Homepage {
        Objects.requireNonNull(finalUrl, "finalUrl");
        body = Objects.requireNonNull(body, "body").clone();
    }

    @Override
    public byte[] body() {
        return body.clone();
    }

    @Override
    public boolean equals(Object other) {
        return other instanceof Homepage homepage
                && finalUrl.equals(homepage.finalUrl)
                && Arrays.equals(body, homepage.body);
    }

    @Override
    public int hashCode() {
        return 31 * finalUrl.hashCode() + Arrays.hashCode(body);
    }

    @Override
    public String toString() {
        return "Homepage[finalUrl=" + finalUrl + ", bytes=" + body.length + "]";
    }
}
