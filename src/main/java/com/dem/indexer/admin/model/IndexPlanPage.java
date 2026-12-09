package com.dem.indexer.admin.model;

import com.dem.indexer.db.repo.model.IndexPlanEntry;
import java.util.List;

public record IndexPlanPage(
        int page, int size, long totalItems, long totalPages, String next, List<IndexPlanEntry> items) {

    public IndexPlanPage {
        items = List.copyOf(items);
    }

    public boolean hasNextPage() {
        return page + 1L < totalPages;
    }

    public IndexPlanPage withNext(String nextUrl) {
        return new IndexPlanPage(page, size, totalItems, totalPages, nextUrl, items);
    }
}
