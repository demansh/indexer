package com.dem.indexer.admin.model;

public class SiteNotFoundException extends RuntimeException {

    public SiteNotFoundException(long id) {
        super("No index plan site with id " + id);
    }
}
