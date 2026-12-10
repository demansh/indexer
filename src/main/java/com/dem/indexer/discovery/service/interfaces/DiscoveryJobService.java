package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import java.util.function.BooleanSupplier;

/**
 * Runs discovery for the sites of the index plan as they become due.
 */
public interface DiscoveryJobService {

    /**
     * Loads the input file once, then runs passes over due sites until the job stops. After a pass that finds no
     * due site it waits {@code indexer.discovery.idle-poll-interval} before the next one.
     *
     * @param stopRequested polled by the job; once it returns {@code true} the job stops as described in
     *     {@link #runPass(BooleanSupplier)}
     */
    void run(BooleanSupplier stopRequested);

    /**
     * Checks in parallel every site due at the start of the pass and saves each result with its next discovery
     * time. Sites interrupted on stop or not saved stay due for a later pass.
     *
     * @param stopRequested polled by the pass; once it returns {@code true} no new sites start and sites in flight
     *     get {@code indexer.discovery.shutdown-grace-period} before they are interrupted
     * @return totals of the pass; {@code completed} is {@code false} if the pass stopped early
     */
    DiscoveryPassSummary runPass(BooleanSupplier stopRequested);
}
