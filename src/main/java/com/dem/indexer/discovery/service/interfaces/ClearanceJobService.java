package com.dem.indexer.discovery.service.interfaces;

import com.dem.indexer.discovery.model.ClearanceSummary;
import java.util.function.BooleanSupplier;

/**
 * Runs clearance for every pending site of the index plan.
 */
public interface ClearanceJobService {

    /**
     * Loads the input file, then checks pending sites in parallel and saves each result. Blocks until no pending
     * sites are left or the run stops; sites interrupted on stop or not saved stay pending for the next run.
     *
     * @param stopRequested polled by the run; once it returns {@code true} no new sites start and sites in flight
     *     get {@code indexer.clearance.shutdown-grace-period} before they are interrupted
     * @return totals of the run; {@code completed} is {@code false} if the run stopped early
     */
    ClearanceSummary run(BooleanSupplier stopRequested);
}
