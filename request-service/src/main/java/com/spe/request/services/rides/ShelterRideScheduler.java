package com.spe.request.services.rides;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/** Runs the ride linker every RIDES_INTERVAL. Off with app.rides.enabled=false (tests run it by hand). */
@Component
@ConditionalOnProperty(name = "app.rides.enabled", havingValue = "true", matchIfMissing = true)
public class ShelterRideScheduler {

    private static final Logger log = LoggerFactory.getLogger(ShelterRideScheduler.class);

    private final ShelterRideService rides;

    public ShelterRideScheduler(ShelterRideService rides) {
        this.rides = rides;
    }

    @Scheduled(fixedDelayString = "${app.rides.interval}", initialDelayString = "${app.rides.interval}")
    public void tick() {
        try {
            rides.runOnce();
        } catch (RuntimeException e) {
            log.warn("ride linker pass failed: {}", e.getMessage()); // the next pass tries again
        }
    }
}
