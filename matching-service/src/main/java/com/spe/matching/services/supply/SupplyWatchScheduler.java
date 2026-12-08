package com.spe.matching.services.supply;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs SupplyWatch every SUPPLY_WATCH_INTERVAL. Off with app.matching.supply-watch.enabled=false (tests run it by hand). */
@Component
@ConditionalOnProperty(name = "app.matching.supply-watch.enabled", havingValue = "true", matchIfMissing = true)
public class SupplyWatchScheduler {

    private static final Logger log = LoggerFactory.getLogger(SupplyWatchScheduler.class);

    private final SupplyWatch watch;

    public SupplyWatchScheduler(SupplyWatch watch) {
        this.watch = watch;
    }

    @Scheduled(fixedDelayString = "${app.matching.supply-watch.interval}", initialDelayString = "${app.matching.supply-watch.interval}")
    public void tick() {
        try {
            watch.runOnce();
        } catch (RuntimeException e) {
            // storage or broker briefly unavailable: the next pass looks again (and back far enough)
            log.warn("supply watch pass failed: {}", e.getMessage());
        }
    }
}
