package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.db.repo.IndexPlanRepository;
import com.dem.indexer.db.repo.model.DiscoveryResult;
import com.dem.indexer.db.repo.model.DiscoverySchedule;
import com.dem.indexer.db.repo.model.DiscoveryStatus;
import com.dem.indexer.db.repo.model.DueCursor;
import com.dem.indexer.db.repo.model.DueSite;
import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.model.DiscoveryPassSummary;
import com.dem.indexer.discovery.service.interfaces.DiscoverySchedulePolicy;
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

final class DiscoveryPass {

    static final String INTERNAL_ERROR = "internal";

    private static final Logger log = LoggerFactory.getLogger(DiscoveryPass.class);
    private static final long POLL_MILLIS = 50;

    private final IndexPlanRepository repository;
    private final SiteCheckService siteCheckService;
    private final DiscoverySchedulePolicy schedulePolicy;
    private final DiscoveryProperties properties;
    private final Clock clock;
    private final BooleanSupplier stopRequested;
    private final OffsetDateTime passStart;
    private final Semaphore permits;
    private final AtomicBoolean stopping = new AtomicBoolean();
    private final AtomicInteger consecutiveDbErrors = new AtomicInteger();
    private final AtomicLong processed = new AtomicLong();
    private final AtomicLong succeeded = new AtomicLong();
    private final AtomicLong failed = new AtomicLong();
    private final AtomicLong retired = new AtomicLong();
    private final AtomicLong leftPending = new AtomicLong();
    private final long startNanos = System.nanoTime();
    private volatile long stopNanos;

    DiscoveryPass(
            IndexPlanRepository repository,
            SiteCheckService siteCheckService,
            DiscoverySchedulePolicy schedulePolicy,
            DiscoveryProperties properties,
            Clock clock,
            BooleanSupplier stopRequested) {
        this.repository = repository;
        this.siteCheckService = siteCheckService;
        this.schedulePolicy = schedulePolicy;
        this.properties = properties;
        this.clock = clock;
        this.stopRequested = stopRequested;
        this.passStart = OffsetDateTime.now(clock);
        this.permits = new Semaphore(properties.concurrency());
    }

    DiscoveryPassSummary execute() {
        ExecutorService executor = Executors.newThreadPerTaskExecutor(
                Thread.ofVirtual().name("discovery-site-", 0).factory());
        try {
            dispatchDueSites(executor);
            awaitSitesInFlight(executor);
        } catch (InterruptedException e) {
            stop("the job thread was interrupted");
            executor.shutdownNow();
            Thread.currentThread().interrupt();
        }
        return new DiscoveryPassSummary(
                succeeded.get(),
                failed.get(),
                retired.get(),
                leftPending.get(),
                !stopping.get(),
                Duration.ofNanos(System.nanoTime() - startNanos));
    }

    private void dispatchDueSites(ExecutorService executor) throws InterruptedException {
        DueCursor cursor = DueCursor.START;
        while (!shouldStop()) {
            List<DueSite> batch = fetchDue(cursor);
            if (batch.isEmpty()) {
                return;
            }
            for (DueSite site : batch) {
                if (!acquirePermit()) {
                    return;
                }
                executor.execute(() -> process(site));
                cursor = DueCursor.after(site);
            }
        }
    }

    private List<DueSite> fetchDue(DueCursor after) {
        try {
            return repository.fetchDue(passStart, after, properties.fetchBatchSize());
        } catch (RuntimeException e) {
            log.error("Failed to fetch due sites after {}", after, e);
            stop("fetching due sites failed");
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

    private void process(DueSite site) {
        try {
            check(site).ifPresentOrElse(result -> save(site, result), leftPending::incrementAndGet);
        } finally {
            permits.release();
            logProgressIfDue(processed.incrementAndGet());
        }
    }

    private Optional<DiscoveryResult> check(DueSite site) {
        try {
            DiscoveryResult result = siteCheckService.check(site.domain());
            return Thread.currentThread().isInterrupted() ? Optional.empty() : Optional.of(result);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Optional.empty();
        } catch (RuntimeException e) {
            if (Thread.currentThread().isInterrupted()) {
                return Optional.empty();
            }
            log.warn("Unexpected error while checking {}", site.domain(), e);
            return Optional.of(DiscoveryResult.failed(null, null, INTERNAL_ERROR));
        }
    }

    private void save(DueSite site, DiscoveryResult result) {
        DiscoverySchedule schedule;
        try {
            OffsetDateTime now = OffsetDateTime.now(clock);
            schedule = schedulePolicy.next(result, site.failures(), now);
            repository.saveDiscovery(site.id(), result, now, schedule);
        } catch (RuntimeException e) {
            leftPending.incrementAndGet();
            int errors = consecutiveDbErrors.incrementAndGet();
            log.error("Failed to save discovery of {} ({} consecutive save errors)", site.domain(), errors, e);
            if (errors >= properties.maxConsecutiveDbErrors()) {
                stop(errors + " consecutive save errors");
            }
            return;
        }
        consecutiveDbErrors.set(0);
        if (result.status() == DiscoveryStatus.SUCCESS) {
            succeeded.incrementAndGet();
            return;
        }
        failed.incrementAndGet();
        if (schedule.isRetired()) {
            retired.incrementAndGet();
            log.info(
                    "Retired {} after {} failures in a row, last: {}",
                    site.domain(),
                    schedule.failures(),
                    result.error());
        }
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
            log.warn("Stopping discovery: {}; no new sites start, {} in flight", reason, sitesInFlight());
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
        log.info(
                "Discovery progress: processed {}, success {}, failed {}, retired {}, {} sites/s",
                processedSites,
                succeeded.get(),
                failed.get(),
                retired.get(),
                ratePerSecond(processedSites, Duration.ofNanos(System.nanoTime() - startNanos)));
    }

    static String ratePerSecond(long sites, Duration elapsed) {
        double elapsedSeconds = Math.max(elapsed.toNanos() / 1e9, 1e-3);
        return String.format(Locale.ROOT, "%.1f", sites / elapsedSeconds);
    }
}
