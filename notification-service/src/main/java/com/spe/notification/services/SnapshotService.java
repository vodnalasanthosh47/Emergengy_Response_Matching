package com.spe.notification.services;

import com.spe.notification.config.AppProperties;
import com.spe.notification.models.ReportedLocation;
import com.spe.notification.models.records.Volunteer;
import com.spe.notification.repository.StorageRepository;
import com.spe.notification.services.domain.Geohash;
import com.spe.notification.services.domain.Times;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executor;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Service;

/**
 * Saves a volunteer's position at most once per SNAPSHOT_INTERVAL (N7), so matching always knows
 * roughly where online volunteers are without a database write per GPS frame. The write moves
 * indexes.geoCell too (IndexBuilder), which is what matching searches on. A volunteer's socket
 * stays on one replica, so a throttle per replica is enough.
 */
@Service
public class SnapshotService {

    private static final Logger log = LoggerFactory.getLogger(SnapshotService.class);

    private final Map<String, Instant> lastSnapshot = new ConcurrentHashMap<>();
    private final StorageRepository storage;
    private final Executor executor;
    private final Clock clock;
    private final Duration interval;

    public SnapshotService(StorageRepository storage, @Qualifier("snapshotExecutor") Executor executor, Clock clock,
                           AppProperties props) {
        this.storage = storage;
        this.executor = executor;
        this.clock = clock;
        this.interval = props.streams().snapshotInterval();
    }

    /** True if a snapshot was started for this frame. */
    public boolean maybeSnapshot(String volunteerId, double lat, double lng) {
        Instant now = Times.now(clock);
        boolean[] due = {false};
        lastSnapshot.compute(volunteerId, (k, last) -> {
            if (last != null && now.isBefore(last.plus(interval))) {
                return last;
            }
            due[0] = true;
            return now;
        });
        if (due[0]) {
            executor.execute(() -> save(volunteerId, new ReportedLocation(lat, lng, Geohash.encode(lat, lng), now)));
        }
        return due[0];
    }

    /** The volunteer disconnected: the next connection may snapshot at once. */
    public void forget(String volunteerId) {
        lastSnapshot.remove(volunteerId);
    }

    private void save(String volunteerId, ReportedLocation location) {
        try {
            storage.update(volunteerId, Volunteer.class, v -> {
                ReportedLocation current = v.getCurrentLocation();
                if (current != null && current.reportedAt() != null && !current.reportedAt().isBefore(location.reportedAt())) {
                    return Optional.empty(); // a newer snapshot landed first
                }
                v.setCurrentLocation(location);
                return Optional.of(v);
            });
        } catch (RuntimeException e) {
            log.warn("position snapshot for {} not saved: {}", volunteerId, e.getMessage());
        }
    }
}
