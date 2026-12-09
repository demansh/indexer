package com.dem.indexer.admin.service.interfaces;

import com.dem.indexer.admin.model.IndexPlanPage;

/** Reads the index plan page by page for the admin API. */
public interface IndexPlanAdminService {

    int MAX_PAGE_SIZE = 500;

    /** Returns rows of {@code index_plan} ordered by id; throws {@code InvalidPageRequestException} on bad input. */
    IndexPlanPage fetchPage(int page, int size);
}
