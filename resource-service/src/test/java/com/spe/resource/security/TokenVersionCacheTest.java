package com.spe.resource.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.spe.resource.config.AppProperties;
import com.spe.resource.config.CoordinatorClientConfig;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.repository.CoordinatorApi;
import com.spe.resource.repository.FakeCoordinator;
import com.spe.resource.repository.IndexBuilder;
import com.spe.resource.repository.StorageRepository;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.json.JsonMapper;

class TokenVersionCacheTest {

    /** A clock tests move by hand. */
    static class MovableClock extends Clock {
        Instant now = Instant.parse("2026-11-18T12:00:00Z");

        @Override public ZoneId getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    static final String ID = "user:ab12cd34:u1";

    FakeCoordinator coord;
    MovableClock clock = new MovableClock();
    TokenVersionCache cache;

    @BeforeEach
    void setUp() throws Exception {
        coord = new FakeCoordinator();
        AppProperties props = new AppProperties(
                new AppProperties.Coordinator(coord.url(), "t", Duration.ofSeconds(10)),
                new AppProperties.Jwt("x".repeat(32), Duration.ofHours(24), Duration.ofSeconds(60)),
                new AppProperties.Storage(5, Duration.ofMillis(1), 200),
                new AppProperties.Auth(Duration.ofMinutes(5)),
                new AppProperties.PasswordReset(Duration.ofMinutes(10), 5, Duration.ofSeconds(60), Duration.ofMinutes(10), "noreply@test"));
        StorageRepository repo = new StorageRepository(new CoordinatorApi(CoordinatorClientConfig.build(props.coordinator())),
                JsonMapper.builder().build(), new IndexBuilder(), props);
        cache = new TokenVersionCache(repo, clock, props);
    }

    @AfterEach
    void tearDown() {
        coord.close();
    }

    long reads() {
        return coord.requests.stream().filter(r -> r.method().equals("GET")).count();
    }

    @Test
    void readsOnceThenTrustsForTheTtl() {
        coord.bump(ID, Map.of("tokenVersion", 1));
        assertThat(cache.current(ID)).isEqualTo(1);

        coord.bump(ID, Map.of("tokenVersion", 2)); // password changed via another replica
        clock.now = clock.now.plusSeconds(59);
        assertThat(cache.current(ID)).isEqualTo(1); // still trusted
        assertThat(reads()).isEqualTo(1);

        clock.now = clock.now.plusSeconds(2);
        assertThat(cache.current(ID)).isEqualTo(2); // re-read after 60 s
        assertThat(reads()).isEqualTo(2);
    }

    /** This replica changed the password: it knows the new version at once, without a read. */
    @Test
    void rememberUpdatesImmediately() {
        cache.remember(ID, 5);
        assertThat(cache.current(ID)).isEqualTo(5);
        assertThat(reads()).isZero();
    }

    @Test
    void missingAccount() {
        assertThatThrownBy(() -> cache.current(ID)).isInstanceOf(NotFoundException.class);
    }
}
