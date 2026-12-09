package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.ClearanceResult;
import com.dem.indexer.db.repo.model.ClearanceStatus;
import com.dem.indexer.db.repo.model.PendingSite;
import com.dem.indexer.discovery.config.ClearanceProperties;
import com.dem.indexer.discovery.model.ClearanceSummary;
import com.dem.indexer.discovery.service.interfaces.SiteCheckService;
import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Semaphore;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BooleanSupplier;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

final class ClearanceRun {

    static final String INTERNAL_ERROR = "internal";

    private static final Logger log = LoggerFactory.getLogger(ClearanceRun.class);
    private static final long POLL_MILLIS = 50;

    private final IndexPlanRepository repository;
    private final SiteCheckService siteCheckService;
    private final ClearanceProperties properties;
    private final Clock clock;
    private final BooleanSupplier stopRequested;
    private final Semaphore permits;
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final AtomicInteger consecutiveDbErrors = new AtomicInteger();
    private final AtomicLong processed = new AtomicLong();
    private final AtomicLong succeeded = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong leftPending = new AtomicLong();
    private final long startNanos = System.nanoTime();
    private volatile long stopNanos;

    ClearanceRun(
            IndexPlanRepository repository,
            SiteCheckService siteCheckService,
            ClearanceProperties properties,
            Clock clock,
            BooleanSupplier stopRequested) {
        this.repository = repository;
        this.siteCheckService = siteCheckService;
        this.properties = properties;
        this.clock = clock;
        this.stopRequested = stopRequested;
        this.permits = new Semaphore(properties.concurrency());
    }

    ClearanceSummary execute() {
        ExecutorService executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("clearance-site-", 0).factory());
        try {
            dispatchPendingSites(executor);
            awaitSitesInFlight(executor);
        } catch (InterruptedException e) {
            stop("the job thread was interrupted");
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        return new ClearanceSummary(
                succeeded.get(),
                failed.get(),
                leftPending.get(),
                !stopping.get(),
                Duration.ofNanos(System.nanoTime() - startNanos));
    }

    private void dispatchPendingSites(ExecutorService executor) throws InterruptedException {
        long lastId = 0;
        while (!shouldStop()) {
            List<PendingSite> batch = fetchPending(lastId);
            if (batch.isEmpty()) {
                return;
            }
            for (PendingSite site : batch) {
                if (!acquirePermit()) {
                    return;
                }
                executor.execute(() -> process(site));
                lastId = site.id();
            }
        }
    }

    private List<PendingSite> fetchPending(long afterId) {
        try {
            return repository.fetchPending(afterId, properties.fetchBatchSize());
        } catch (RuntimeException e) {
            log.error("Failed to fetch pending sites after id {}", afterId, e);
            stop("fetching pending sites failed");
            return List.of();
        }
    }

    private boolean acquirePermit() throws InterruptedException {
        while (!shouldStop()) {
            if (!permits.tryAcquire(POLL_MILLIS, TimeUnit.MILLISECONDS)) {
                continue;
            }
            if (!shouldStop()) {
                return true;
            }
            permits.release();
        }
        return false;
    }

    private void awaitSitesInFlight(ExecutorService executor) throws InterruptedException {
        executor.shutdown();
        while (!executor.awaitTermination(POLL_MILLIS, TimeUnit.MILLISECONDS)) {
            if (shouldStop() && isGracePeriodOver()) {
                interruptSitesInFlight(executor);
                return;
            }
        }
    }

    private void interruptSitesInFlight(ExecutorService executor) throws InterruptedException {
        log.warn("Interrupting {} sites still in flight after the shutdown grace period", sitesInFlight());
        executor.shutdownNow();
        Duration gracePeriod = properties.shutdownGracePeriod();
        if (!executor.awaitTermination(gracePeriod.toMillis(), TimeUnit.MILLISECONDS)) {
            log.warn("{} sites did not finish {} after being interrupted", sitesInFlight(), gracePeriod);
        }
    }

    private void process(PendingSite site) {
        try {
            check(site).ifPresentOrElse(result -> save(site, result), leftPending::incrementAndGet);
        } finally {
            permits.release();
            logProgressIfDue(processed.incrementAndGet());
        }
    }

    private Optional<ClearanceResult> check(PendingSite site) {
        try {
            ClearanceResult result = siteCheckService.check(site.domain());
            return Thread.currentThread().isInterrupted() ? Optional.empty() : Optional.of(result);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                return Optional.empty();
            }
            log.warn("Unexpected error while checking {}", site.domain(), e);
            return Optional.of(ClearanceResult.failed(null, null, INTERNAL_ERROR));
        }
    }

    private void save(PendingSite site, ClearanceResult result) {
        try {
            repository.saveClearance(site.id(), result, OffsetDateTime.now(clock));
        } catch (RuntimeException e) {
            leftPending.incrementAndGet();
            int errors = consecutiveDbErrors.incrementAndGet();
            log.error("Failed to save clearance of {} ({} consecutive save errors)", site.domain(), errors, e);
            if (errors >= properties.maxConsecutiveDbErrors()) {
                stop(errors + " consecutive save errors");
            }
            return;
        }
        consecutiveDbErrors.set(0);
        (result.status() == ClearanceStatus.SUCCESS ? succeeded : failed).incrementAndGet();
    }

    private boolean shouldStop() {
        if (!stopping.get() && stopRequested.getAsBoolean()) {
            stop("shutdown requested");
        }
        return stopping.get();
    }

    private void stop(String reason) {
        if (stopping.compareAndSet(false, true)) {
            stopNanos = System.nanoTime();
            log.warn("Stopping clearance: {}; no new sites start, {} in flight", reason, sitesInFlight());
        }
    }

    private boolean isGracePeriodOver() {
        return System.nanoTime() - stopNanos >= properties.shutdownGracePeriod().toNanos();
    }

    private int sitesInFlight() {
        return properties.concurrency() - permits.availablePermits();
    }

    private void logProgressIfDue(long processedSites) {
        if (processedSites % properties.progressLogEvery() != 0) {
            return;
        }
        double elapsedSeconds = Math.max((System.nanoTime() - startNanos) / 1e9, 1e-3);
        log.info(
                "Clearance progress: processed {}, success {}, failed {}, {} sites/s",
                processedSites,
                succeeded.get(),
                failed.get(),
                String.format(Locale.ROOT, "%.1f", processedSites / elapsedSeconds));
    }
}
