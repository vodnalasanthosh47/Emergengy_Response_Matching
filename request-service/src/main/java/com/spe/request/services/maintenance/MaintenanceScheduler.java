package com.spe.request.services.maintenance;

import com.spe.request.config.AppProperties;
import java.util.concurrent.ThreadLocalRandom;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Runs the maintenance loop every MAINTENANCE_INTERVAL in every replica, after a random pause of up
 * to a fifth of the interval so the replicas do not all query storage at the same moment.
 * Off with app.maintenance.enabled=false (tests run the loop by hand).
 */
@Component
@ConditionalOnProperty(name = "app.maintenance.enabled", havingValue = "true", matchIfMissing = true)
public class MaintenanceScheduler {

    private final MaintenanceService maintenance;
    private final long maxJitterMs;

    public MaintenanceScheduler(MaintenanceService maintenance, AppProperties props) {
        this.maintenance = maintenance;
        this.maxJitterMs = props.maintenance().interval().toMillis() / 5;
    }

    @Scheduled(fixedDelayString = "${app.maintenance.interval}", initialDelayString = "${app.maintenance.interval}")
    public void tick() throws InterruptedException {
        Thread.sleep(ThreadLocalRandom.current().nextLong(maxJitterMs + 1));
        maintenance.runOnce();
    }
}
