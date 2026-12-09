package com.dem.indexer.admin.service.impl;

import com.dem.indexer.admin.model.IndexPlanPage;
import com.dem.indexer.admin.model.InvalidPageRequestException;
import com.dem.indexer.admin.service.interfaces.IndexPlanAdminService;
import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.IndexPlanEntry;
import com.dem.indexer.role.ConditionalOnApiRole;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
@ConditionalOnApiRole
public class DefaultIndexPlanAdminService implements IndexPlanAdminService {

    private final IndexPlanRepository repository;

    public DefaultIndexPlanAdminService(IndexPlanRepository repository) {
        this.repository = repository;
    }

    @Override
    public IndexPlanPage fetchPage(int page, int size) {
        if (page < 0) {
            throw new InvalidPageRequestException("page must be >= 0");
        }
        if (size < 1 || size > MAX_PAGE_SIZE) {
            throw new InvalidPageRequestException("size must be between 1 and " + MAX_PAGE_SIZE);
        }
        long totalItems = repository.countAll();
        long totalPages = (totalItems + size - 1) / size;
        long offset = (long) page * size;
        List<IndexPlanEntry> items = offset < totalItems ? repository.fetchPage(offset, size) : List.of();
        return new IndexPlanPage(page, size, totalItems, totalPages, null, items);
    }
}
