package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.discovery.config.ClearanceProperties;
import com.dem.indexer.discovery.model.ClearanceSummary;
import com.dem.indexer.discovery.service.interfaces.ClearanceJobService;
import com.dem.indexer.discovery.service.interfaces.IndexPlanLoadService;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.Clock;
import java.util.Objects;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultClearanceJobService implements ClearanceJobService {

    private static final Logger log = LoggerFactory.getLogger(DefaultClearanceJobService.class);

    private final IndexPlanLoadService loadService;
    private final IndexPlanRepository repository;
    private final SiteCheckService siteCheckService;
    private final ClearanceProperties properties;
    private final Clock clock;

    public DefaultClearanceJobService(
            IndexPlanLoadService loadService,
            IndexPlanRepository repository,
            SiteCheckService siteCheckService,
            ClearanceProperties properties,
            Clock clock) {
        this.loadService = loadService;
        this.repository = repository;
        this.siteCheckService = siteCheckService;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public ClearanceSummary run(BooleanSupplier stopRequested) {
        Objects.requireNonNull(stopRequested, "stopRequested");
        loadService.load();
        log.info(
                "Clearance started: concurrency {}, fetch batch size {}",
                properties.concurrency(),
                properties.fetchBatchSize());
        ClearanceSummary summary =
                new ClearanceRun(repository, siteCheckService, properties, clock, stopRequested).execute();
        log.info(
                "Clearance {}: processed {}, success {}, failed {}, left pending {}, in {} s",
                summary.completed() ? "completed" : "stopped",
                summary.processed(),
                summary.succeeded(),
                summary.failed(),
                summary.leftPending(),
                summary.elapsed().toSeconds());
        return summary;
    }
}
