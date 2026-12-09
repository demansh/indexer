package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.discovery.model.LoadSummary;

/**
 * Loads the site list from {@code indexer.clearance.input-file} into the index plan.
 */
public interface IndexPlanLoadService {

    /**
     * Streams the input file, normalizes each line to a lowercase domain, skips empty lines and inserts the domains
     * in batches. Domains already in the plan are skipped, so repeated loads are idempotent.
     *
     * @return the number of read lines and newly inserted rows
     * @throws IllegalStateException if the input file property is not set
     * @throws java.io.UncheckedIOException if the input file cannot be read
     */
    LoadSummary load();
}
