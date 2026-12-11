package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import com.dem.indexer.discovery.service.interfaces.DiscoveryJobService;
import com.dem.indexer.discovery.service.interfaces.DiscoverySaveService;
import com.dem.indexer.discovery.service.interfaces.DiscoverySchedulePolicy;
import com.dem.indexer.discovery.service.interfaces.IndexPlanLoadService;
import com.dem.indexer.discovery.service.interfaces.SiteDiscoveryService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.Clock;
import java.util.Objects;
import java.util.concurrent.TimeUnit;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
public class DefaultDiscoveryJobService implements DiscoveryJobService {

    private static final Logger log = LoggerFactory.getLogger(DefaultDiscoveryJobService.class);
    private static final long IDLE_POLL_STEP_NANOS = TimeUnit.MILLISECONDS.toNanos(50);

    private final IndexPlanLoadService loadService;
    private final IndexPlanRepository repository;
    private final SiteDiscoveryService siteDiscoveryService;
    private final DiscoverySaveService saveService;
    private final DiscoverySchedulePolicy schedulePolicy;
    private final DiscoveryProperties properties;
    private final Clock clock;

    public DefaultDiscoveryJobService(
            IndexPlanLoadService loadService,
            IndexPlanRepository repository,
            SiteDiscoveryService siteDiscoveryService,
            DiscoverySaveService saveService,
            DiscoverySchedulePolicy schedulePolicy,
            DiscoveryProperties properties,
            Clock clock) {
        this.loadService = loadService;
        this.repository = repository;
        this.siteDiscoveryService = siteDiscoveryService;
        this.saveService = saveService;
        this.schedulePolicy = schedulePolicy;
        this.properties = properties;
        this.clock = clock;
    }

    @Override
    public void run(BooleanSupplier stopRequested) {
        Objects.requireNonNull(stopRequested, "stopRequested");
        loadService.load();
        log.info(
                "Discovery started: concurrency {}, fetch batch size {}, idle poll interval {}",
                properties.concurrency(),
                properties.fetchBatchSize(),
                properties.idlePollInterval());
        while (!stopRequested.getAsBoolean()) {
            DiscoveryPassSummary summary = runPass(stopRequested);
            if (!summary.completed() || (summary.processed() == 0 && !waitIdle(stopRequested))) {
                break;
            }
        }
        log.info("Discovery stopped");
    }

    @Override
    public DiscoveryPassSummary runPass(BooleanSupplier stopRequested) {
        Objects.requireNonNull(stopRequested, "stopRequested");
        DiscoveryPassSummary summary = new DiscoveryPass(
                        repository, siteDiscoveryService, saveService, schedulePolicy, properties, clock, stopRequested)
                .execute();
        if (summary.processed() == 0 && summary.completed()) {
            log.debug("Discovery pass found no due sites");
            return summary;
        }
        log.info(
                "Discovery pass {}: processed {}, success {}, failed {} ({}), retired {}, rejected sitemaps {},"
                        + " left pending {}, {} sites/s, in {} s",
                summary.completed() ? "completed" : "stopped",
                summary.processed(),
                summary.succeeded(),
                summary.failed(),
                DiscoveryPass.describeFailures(summary.failuresByStep()),
                summary.retired(),
                DiscoveryPass.describeRejections(summary.sitemapRejections()),
                summary.leftPending(),
                DiscoveryPass.ratePerSecond(summary.processed(), summary.elapsed()),
                summary.elapsed().toSeconds());
        return summary;
    }

    private boolean waitIdle(BooleanSupplier stopRequested) {
        long deadline = System.nanoTime() + properties.idlePollInterval().toNanos();
        while (!stopRequested.getAsBoolean()) {
            long remaining = deadline - System.nanoTime();
            if (remaining <= 0) {
                return true;
            }
            try {
                TimeUnit.NANOSECONDS.sleep(Math.min(remaining, IDLE_POLL_STEP_NANOS));
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return false;
    }
}
