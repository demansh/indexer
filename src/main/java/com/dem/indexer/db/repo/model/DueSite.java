package com.dem.indexer.db.repo.model;

import java.time.OffsetDateTime;
import java.util.Objects;

public record DueSite(long id, String domain, OffsetDateTime dueAt, int failures) {

    public DueSite {
        Objects.requireNonNull(domain, "domain");
        Objects.requireNonNull(dueAt, "dueAt");
    }
}
