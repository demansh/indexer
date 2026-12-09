package com.dem.indexer.discovery.service.impl;

final class FetchException extends Exception {

    private final FetchFailure failure;

    FetchException(FetchFailure failure) {
        super(failure.reason(), null, false, false);
        this.failure = failure;
    }

    FetchFailure failure() {
        return failure;
    }
}
