package com.tomato.live.location;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Removes riders silent for 60+ seconds from Redis, so GEO searches stay small.
 * Matching ALSO checks last-seen time itself, so correctness never depends on this task's timing.
 * Redis only: costs no database compute.
 */
@Component
public class OfflineSweeper {

    private static final Logger log = LoggerFactory.getLogger(OfflineSweeper.class);
    private final RiderLocationStore store;

    public OfflineSweeper(RiderLocationStore store) {
        this.store = store;
    }

    @Scheduled(fixedDelay = 15_000, initialDelay = 15_000)
    public void sweep() {
        try {
            int removed = store.removeOffline();
            if (removed > 0) {
                log.info("Marked {} silent riders offline", removed);
            }
        } catch (RuntimeException e) {
            log.warn("Offline sweep failed: {}", e.getMessage());
        }
    }
}
