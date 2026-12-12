package com.spe.resource.repository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.spe.resource.config.AppProperties;
import com.spe.resource.config.CoordinatorClientConfig;
import com.spe.resource.config.RequestIdFilter;
import com.spe.resource.exceptions.AlreadyExistsException;
import com.spe.resource.exceptions.ApiException;
import com.spe.resource.exceptions.NotFoundException;
import com.spe.resource.exceptions.UnavailableException;
import com.spe.resource.models.storage.QueryResult;
import com.spe.resource.models.storage.Stored;
import com.spe.resource.models.storage.Updated;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import tools.jackson.databind.json.JsonMapper;

class StorageRepositoryTest {

    record Loc(String geoCell) {}

    record Thing(String name, int count, Loc location) {}

    static final String KEY = "user:ab12cd34:u1";
    // Generous: the fake answers in milliseconds, but a CI machine running several builds at
    // once can stall a call for seconds, which would look like an unreachable Coordinator.
    static final Duration COORDINATOR_TIMEOUT = Duration.ofSeconds(10);

    FakeCoordinator coord;
    StorageRepository repo;

    @BeforeEach
    void setUp() throws Exception {
        coord = new FakeCoordinator();
        repo = repoFor(coord.url());
    }

    @AfterEach
    void tearDown() {
        coord.close();
        MDC.clear();
    }

    static StorageRepository repoFor(String url) {
        AppProperties props = new AppProperties(
                new AppProperties.Coordinator(url, "secret-token", COORDINATOR_TIMEOUT),
                new AppProperties.Jwt("x".repeat(32), Duration.ofHours(24), Duration.ofSeconds(60)),
                new AppProperties.Storage(5, Duration.ofMillis(1), 200),
                new AppProperties.Auth(Duration.ofMinutes(5)),
                new AppProperties.PasswordReset(Duration.ofMinutes(10), 5, Duration.ofSeconds(60), Duration.ofMinutes(10), "noreply@test"));
        CoordinatorApi api = new CoordinatorApi(CoordinatorClientConfig.build(props.coordinator()));
        return new StorageRepository(api, JsonMapper.builder().build(), new IndexBuilder(), props);
    }

    static Map<String, Object> thing(String name, int count) {
        return Map.of("name", name, "count", count, "location", Map.of("geoCell", "tdr1w"));
    }

    long puts() {
        return coord.requests.stream().filter(r -> r.method().equals("PUT")).count();
    }

    // --- get

    @Test
    void getReadsTypedRecord() {
        coord.bump(KEY, thing("a", 3));
        Stored<Thing> s = repo.get(KEY, Thing.class);
        assertThat(s.value()).isEqualTo(new Thing("a", 3, new Loc("tdr1w")));
        assertThat(s.version()).isEqualTo(1);
        assertThat(s.updatedAt()).isEqualTo(Instant.parse("2026-11-18T12:00:00Z"));
    }

    @Test
    void getMissingOrUnavailable() {
        assertThatThrownBy(() -> repo.get(KEY, Thing.class)).isInstanceOf(NotFoundException.class);
        coord.forced.add(503);
        assertThatThrownBy(() -> repo.get(KEY, Thing.class)).isInstanceOf(UnavailableException.class);
    }

    @Test
    void coordinatorDownIsUnavailable() {
        coord.close();
        assertThatThrownBy(() -> repo.get(KEY, Thing.class))
                .isInstanceOf(UnavailableException.class).hasMessage("storage unreachable");
    }

    // --- create

    @Test
    void createSendsVersionZeroIndexesAndHeaders() {
        MDC.put(RequestIdFilter.MDC_KEY, "req-42");
        Stored<Thing> s = repo.create(KEY, new Thing("a", 1, new Loc("tdr1w")));

        assertThat(s.version()).isEqualTo(1);
        FakeCoordinator.Req put = coord.requests.getFirst();
        assertThat(put.method()).isEqualTo("PUT");
        assertThat(put.path()).isEqualTo("/internal/data/" + KEY);
        assertThat(put.token()).isEqualTo("secret-token");
        assertThat(put.requestId()).isEqualTo("req-42");
        assertThat(put.body()).containsEntry("expectedVersion", 0)
                .containsEntry("indexes", Map.of("collection", "user", "geoCell", "tdr1w"));
    }

    @Test
    void createOnTakenKeyFails() {
        coord.bump(KEY, thing("someone else", 9));
        assertThatThrownBy(() -> repo.create(KEY, new Thing("a", 1, null)))
                .isInstanceOf(AlreadyExistsException.class);
    }

    @Test
    void createRetriesOn503() {
        coord.forced.add(503);
        coord.forced.add(503);
        assertThat(repo.create(KEY, new Thing("a", 1, null)).version()).isEqualTo(1);
        assertThat(puts()).isEqualTo(3);
    }

    /** The write landed but the 503 hid it: the retry's 409 is recognised as our own write. */
    @Test
    void createThatLandedBeforeA503IsOurs() {
        coord.landThen503 = true;
        Stored<Thing> s = repo.create(KEY, new Thing("a", 1, new Loc("tdr1w")));
        assertThat(s.version()).isEqualTo(1);
        assertThat(s.value().name()).isEqualTo("a");
    }

    /** After a 503, someone else's record under the same key is still a conflict. */
    @Test
    void createAfter503FindingSomeoneElsesRecordFails() {
        coord.forced.add(503);
        coord.beforePut = () -> {
            if (!coord.docs.containsKey(KEY)) {
                coord.bump(KEY, thing("someone else", 9));
            }
        };
        assertThatThrownBy(() -> repo.create(KEY, new Thing("a", 1, null)))
                .isInstanceOf(AlreadyExistsException.class);
    }

    // --- update

    @Test
    void updateAppliesChange() {
        coord.bump(KEY, thing("a", 1));
        Updated<Thing> u = repo.update(KEY, Thing.class,
                t -> Optional.of(new Thing(t.name(), t.count() + 1, t.location())));
        assertThat(u.changed()).isTrue();
        assertThat(u.doc().version()).isEqualTo(2);
        assertThat(u.doc().value().count()).isEqualTo(2);
        assertThat(coord.docs.get(KEY).indexes()).containsEntry("geoCell", "tdr1w");
    }

    /** Another writer gets in first: we re-read and re-apply on top of their change. */
    @Test
    void updateReappliesAfterConflict() {
        coord.bump(KEY, thing("a", 1));
        AtomicInteger raced = new AtomicInteger();
        coord.beforePut = () -> {
            if (raced.getAndIncrement() == 0) {
                coord.bump(KEY, thing("a", 100));
            }
        };
        AtomicInteger calls = new AtomicInteger();
        Updated<Thing> u = repo.update(KEY, Thing.class, t -> {
            calls.incrementAndGet();
            return Optional.of(new Thing(t.name(), t.count() + 1, t.location()));
        });
        assertThat(calls.get()).isEqualTo(2);
        assertThat(u.doc().value().count()).isEqualTo(101);
        assertThat(u.doc().version()).isEqualTo(3);
    }

    @Test
    void updateWithNoChangeWritesNothing() {
        coord.bump(KEY, thing("a", 1));
        Updated<Thing> u = repo.update(KEY, Thing.class, t -> Optional.empty());
        assertThat(u.changed()).isFalse();
        assertThat(u.doc().version()).isEqualTo(1);
        assertThat(puts()).isZero();
    }

    @Test
    void updateAbortsWhenMutationThrows() {
        coord.bump(KEY, thing("a", 1));
        assertThatThrownBy(() -> repo.update(KEY, Thing.class, t -> {
            throw ApiException.conflict("capacity in use");
        })).hasMessage("capacity in use");
        assertThat(puts()).isZero();
    }

    @Test
    void updateGivesUpAfterTooManyConflicts() {
        coord.bump(KEY, thing("a", 1));
        coord.beforePut = () -> coord.bump(KEY, thing("a", 1)); // always loses the race
        assertThatThrownBy(() -> repo.update(KEY, Thing.class, t -> Optional.of(t)))
                .isInstanceOf(UnavailableException.class);
        assertThat(puts()).isEqualTo(5);
    }

    @Test
    void updateOfMissingRecordIsNotFound() {
        assertThatThrownBy(() -> repo.update(KEY, Thing.class, t -> Optional.of(t)))
                .isInstanceOf(NotFoundException.class);
    }

    // --- query

    @Test
    void queryPassesFilterAndMapsDocs() {
        coord.queryReply = Map.of("docs", List.of(
                        Map.of("key", "user:a:1", "value", thing("a", 1), "version", 4, "updatedAt", "2026-11-18T12:00:00Z"),
                        Map.of("key", "user:b:2", "value", thing("b", 2), "version", 1, "updatedAt", "2026-11-18T12:00:00Z")),
                "partial", true, "truncated", false);

        QueryResult<Thing> q = repo.query(Map.of("indexes.collection", "user"), 50, Thing.class);

        assertThat(q.docs()).extracting(s -> s.value().name()).containsExactly("a", "b");
        assertThat(q.docs().getFirst().version()).isEqualTo(4);
        assertThat(q.partial()).isTrue();
        assertThat(q.truncated()).isFalse();
        assertThat(coord.requests.getFirst().body())
                .containsEntry("filter", Map.of("indexes.collection", "user")).containsEntry("limit", 50);
    }

    @Test
    void queryUnavailable() {
        coord.forced.add(503);
        assertThatThrownBy(() -> repo.query(Map.of(), 10, Thing.class)).isInstanceOf(UnavailableException.class);
    }
}
