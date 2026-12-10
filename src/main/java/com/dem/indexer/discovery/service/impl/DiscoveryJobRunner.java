package com.dem.indexer.discovery.service.impl;

import com.dem.indexer.discovery.config.DiscoveryProperties;
import com.dem.indexer.discovery.service.interfaces.DiscoveryJobService;
import com.dem.indexer.role.ConditionalOnDiscoveryRole;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicBoolean;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBooleanProperty;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.SmartLifecycle;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

@Component
@ConditionalOnDiscoveryRole
@ConditionalOnBooleanProperty("indexer.discovery.enabled")
public class DiscoveryJobRunner implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(DiscoveryJobRunner.class);
    private static final Duration JOIN_MARGIN = Duration.ofSeconds(10);

    private final DiscoveryJobService jobService;
    private final Duration joinTimeout;
    private final AtomicBoolean stopRequested = new AtomicBoolean();
    private volatile boolean running;
    private Thread jobThread;

    public DiscoveryJobRunner(DiscoveryJobService jobService, DiscoveryProperties properties) {
        if (properties.inputFile() == null) {
            throw new IllegalStateException(
                    "indexer.discovery.input-file is not set; it is required when indexer.discovery.enabled=true");
        }
        this.jobService = jobService;
        this.joinTimeout = properties.shutdownGracePeriod().multipliedBy(2).plus(JOIN_MARGIN);
    }

    @EventListener(ApplicationReadyEvent.class)
    public synchronized void startJob() {
        if (jobThread != null || stopRequested.get()) {
            return;
        }
        jobThread = Thread.ofPlatform().name("discovery-job").start(this::runJob);
    }

    @Override
    public void start() {
        running = true;
    }

    @Override
    public void stop() {
        stopRequested.set(true);
        Thread thread;
        synchronized (this) {
            thread = jobThread;
        }
        try {
            if (thread != null && !thread.join(joinTimeout)) {
                log.warn("Discovery job did not stop within {}", joinTimeout);
            }
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } finally {
            running = false;
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    private void runJob() {
        try {
            jobService.run(stopRequested::get);
        } catch (RuntimeException e) {
            log.error("Discovery job failed", e);
        }
    }
}
