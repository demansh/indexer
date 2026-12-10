package com.dem.indexer.db.repo.model;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Objects;

public record DueCursor(OffsetDateTime dueAt, long id) {

    public static final OffsetDateTime NEVER_ATTEMPTED_DUE_AT =
            OffsetDateTime.of(1970, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
    public static final DueCursor START = new DueCursor(NEVER_ATTEMPTED_DUE_AT, 0);

    public DueCursor {
        Objects.requireNonNull(dueAt, "dueAt");
    }

    public static DueCursor after(DueSite site) {
        return new DueCursor(site.dueAt(), site.id());
    }
}
